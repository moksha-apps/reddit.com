package applet

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

object Json : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/**
 * [DONE] is a change that one fitting reply of Reddit confirmed, with no second one heard. Nothing proves that it was this press's own. [SAME] means that nothing was pressed,
 * because it already stood so. [CHANGED] means that nothing was pressed, because it did not stand as the reader saw it. [HELD] means
 * that nothing was pressed, because an earlier attempt for it is not settled. [FAILED] means that Reddit has nothing of it.
 */
enum class Outcome { DONE, SAME, CHANGED, HELD, FAILED, UNSURE }

/** How a press ended. [message] is Reddit's own reason, and [now] is how it stands when that is not what the reader saw. */
class Ended(val outcome: Outcome, val message: String = "", val now: Int? = null)

/** A change to one kind of thing, from the state the reader saw to the one they chose. */
data class Change(val kind: String, val from: Int, val to: Int)

/**
 * Everything that makes Reddit do something, and the one place that sends it to Reddit's page.
 *
 * Only a change in [ENABLED] is ever sent. Its control on Reddit was seen to carry the thing's own ID and the action.
 * Every other change is made by the reader on Reddit's own page. The page first prepares the control and reads how it
 * stands now, so nothing is pressed from a remembered state. A press whose answer was lost is never repeated.
 */
class Actions(private val session: Session, private val account: Account, private val journal: Journal, private val scope: CoroutineScope,
              private val tell: (String) -> Unit) {
    /** Writes on their way. They belong to one account and end with it. */
    private val writes = mutableSetOf<Job>()
    /** Writes on their way now, by their id. */
    private val flying = mutableSetOf<String>()
    /** The attempts at something new that may or may not exist on Reddit, by what they were for. A page that shows this sees it change. */
    private val unsure = mutableStateMapOf<String, Submission>()
    /** Answered writes that the host still has to clear, by what they were for. */
    private val closing = HashMap<String, Job>()
    /** Reddit's page holds one prepared control at a time. */
    private val lane = Mutex()
    private val count = AtomicLong(System.nanoTime())

    /** Runs a write that outlives its page, but not the account. */
    fun go(body: suspend CoroutineScope.() -> Unit) {
        val job = scope.launch(start = CoroutineStart.LAZY, block = body)
        writes += job
        job.invokeOnCompletion { writes -= job }
        job.start()
    }

    /**
     * Prepares the control for [change] of the thing [id] and presses it once. Nothing is sent for a change that is off.
     * [answered] is the one unconfirmed attempt that the reader was asked about and chose to go on from.
     */
    suspend fun press(change: Change, id: String, answered: String? = null): Ended {
        if (change !in ENABLED) return Ended(Outcome.FAILED)
        val owner = account.self?.id ?: return Ended(Outcome.FAILED)
        val target = target(change.kind, id)
        return lane.withLock {
            var ended: Ended? = null
            repeat(2) { attempt ->
                if (!still(owner)) return@withLock Ended(Outcome.FAILED)
                try {
                    val tried = prepared(change, id) { key, ready, answer ->
                        when (ready?.optString("phase")) {
                            "already" -> Ended(Outcome.SAME)
                            "changed" -> Ended(Outcome.CHANGED, now = ready.getInt("now"))
                            "ready" -> {
                                if (!still(owner)) return@prepared Ended(Outcome.FAILED)
                                recall(owner, target, answered)?.let { return@prepared Ended(Outcome.HELD, it) }
                                val sent = submit(owner, target, JSONObject().put("key", key)) ?: return@prepared Ended(Outcome.FAILED)
                                ended = Ended(sent.outcome)
                                // Reddit's own reply counts, even when its page moved before the host could confirm.
                                val said = withTimeoutOrNull(when (sent.outcome) { Outcome.FAILED -> 300; Outcome.DONE -> 1_500; else -> 9_000 }) { answer.await() }
                                val result = when (said?.optString("phase")) {
                                    "handed" -> Ended(Outcome.FAILED)
                                    "answered" -> Ended(if (said.optBoolean("accepted")) Outcome.DONE else Outcome.FAILED, said.optString("message"))
                                    else -> Ended(sent.outcome)
                                }
                                ended = result
                                if (result.outcome == Outcome.UNSURE) keep(sent.identity) else finish(owner, sent.identity)
                                result
                            }
                            // Nothing was pressed, so preparing it again is safe.
                            "failed" -> if (ready.optString("reason") == "slow") null else Ended(Outcome.FAILED)
                            else -> null
                        }
                    }
                    if (tried != null) return@withLock tried
                } catch (_: ClientFailure) {
                    // Once it was pressed, it is not pressed again.
                    ended?.let { return@withLock it }
                }
            }
            Ended(Outcome.FAILED)
        }
    }

    /** Watches one control while [use] works with it. What it says is caught as it arrives, so that no step is missed. */
    private suspend fun <T> prepared(change: Change, id: String, use: suspend (key: String, ready: JSONObject?, answer: Deferred<JSONObject>) -> T): T {
        val key = JSONObject().put("kind", change.kind).put("id", id).put("from", change.from).put("value", change.to).put("nonce", count.incrementAndGet()).toString()
        val ready = CompletableDeferred<JSONObject>()
        val answer = CompletableDeferred<JSONObject>()
        fun hear(json: String): String {
            val value = JSONObject(json).optJSONObject("value") ?: return json
            when (value.optString("phase")) {
                "ready", "already", "changed", "failed" -> ready.complete(value)
                "answered", "handed" -> answer.complete(value)
            }
            return json
        }
        return session.observe(Query(MAIN, "stage", mapOf("feedKey" to key), "account", emptyList(), "private"), Bounds(0, 1), ::hear).use { open ->
            val lost = scope.launch { open.states.first { it is FeedState.Failed || it is FeedState.Closed }; ready.complete(JSONObject()) }
            try { use(key, withTimeoutOrNull(25_000) { ready.await() }, answer) } finally { lost.cancel() }
        }
    }

    /** Whether [owner] is signed in right now, as soon as that is proven. */
    private suspend fun still(owner: String) = account.self?.id == owner && withTimeoutOrNull(20_000) { account.proof.first { it > 0 } } != null && account.self?.id == owner

    /** The attempt for [target] that Reddit neither took nor refused, until the reader looked for it. */
    fun doubt(target: String): String? = unsure[target]?.attemptId

    /** Attempts for a target that the reader put aside. Reddit confirmed none of them. */
    private val aside = mutableStateMapOf<String, Unit>()
    fun aside(target: String) = target in aside

    /**
     * The reader looked for [attempt] and puts it aside. Their answer proves nothing: the attempt stays stored as not
     * confirmed, and the host goes on refusing another write for it. Only this prompt goes away, and a later one stays.
     */
    fun looked(target: String, attempt: String, done: () -> Unit) {
        val owner = account.self?.id ?: return
        val identity = unsure[target]?.takeIf { it.attemptId == attempt } ?: return
        go {
            if (!still(owner) || !journal.aside(owner, identity)) return@go tell("Couldn’t save this yet. Try again in a moment.")
            if (unsure[target] == identity) { unsure.remove(target); aside[target] = Unit; done() }
        }
    }

    private class Sent(val identity: Submission, val outcome: Outcome)

    /** Sends one write once. Its identity is stored first, so a restart can still learn how it ended. Null when nothing was sent. */
    private suspend fun submit(owner: String, target: String, args: JSONObject): Sent? {
        // The host refuses a second write for a target until the first is cleared.
        withTimeoutOrNull(5_000) { closing[target]?.join() }
        val before = try { session.actionRevision(MAIN, TURN, target) } catch (_: ClientFailure) { return null }
        val identity = Submission(MAIN, TURN, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        flying += identity.submissionId
        if (!journal.open(owner, identity) || account.self?.id != owner) {
            flying.remove(identity.submissionId)
            return null
        }
        val status = try { session.perform(identity, args.put("owner", owner), Json).await().status } catch (_: ClientFailure) {
            if (taken(identity)) "uncertain" else "rejected"
        }
        val outcome = when (status) {
            "confirmed" -> Outcome.DONE
            "cancelled", "rejected" -> Outcome.FAILED
            else -> Outcome.UNSURE
        }
        return Sent(identity, outcome)
    }

    /** No answer named this write, so it stays stored as not confirmed until the reader chooses again. */
    private fun keep(identity: Submission) {
        unsure[identity.target] = identity
        flying.remove(identity.submissionId)
    }

    /** Clears an answered write. That may have to wait for the account to be proven again, which nobody should have to watch. */
    private fun finish(owner: String, identity: Submission) {
        val job = scope.launch { try { journal.know(owner, identity); if (reviewed(identity)) journal.close(owner, identity) } finally { flying.remove(identity.submissionId) } }
        closing[identity.target] = job
        job.invokeOnCompletion { if (closing[identity.target] === job) closing.remove(identity.target) }
    }

    /** Whether the host ever took this write. One it refused was not sent, and it keeps nothing of it. */
    private suspend fun taken(identity: Submission): Boolean = try { session.lookup(identity) != null } catch (_: ClientFailure) { true }

    /** Clears a finished write, which would otherwise hold back the next one for its target. */
    private suspend fun reviewed(identity: Submission): Boolean {
        repeat(40) {
            if (runCatching { session.markReviewed(identity) }.isSuccess || !taken(identity)) return true
            delay(300)
        }
        return false
    }

    /** How the host has it: null when it never took it. A write that can't be looked up may have reached Reddit. */
    private suspend fun status(identity: Submission): String? =
        try { session.lookup(identity)?.status } catch (_: ClientFailure) { "uncertain" }

    /**
     * Settles what earlier attempts left for [target] right before the next one is sent, because the host refuses it
     * until then. An unconfirmed attempt is let go only when it is the very one the reader [answered] for. Null when the
     * way is free, or else why nothing may be sent. Then nothing stored has changed.
     */
    private suspend fun recall(owner: String, target: String, answered: String?): String? {
        val left = journal.left(owner)?.filter { it.identity.context == MAIN && it.identity.target == target && it.identity.submissionId !in flying }
            ?: return "Couldn’t read your earlier votes on this phone, so nothing was sent."
        for (one in left) if (!one.known && one.identity.attemptId != answered && status(one.identity) !in SETTLED) {
            unsure[target] = one.identity
            return "Reddit didn’t confirm an earlier vote here, so nothing was sent. Tap the arrow again to check it."
        }
        for ((identity) in left) {
            if (!taken(identity) || reviewed(identity)) journal.close(owner, identity) else return "Your earlier vote here is still being settled. Try again in a moment."
        }
        unsure.remove(target)
        return null
    }

    /** Whose stored attempts have been read. Until then nobody knows which votes are unconfirmed, and none is sent. */
    private var read by mutableStateOf<String?>(null)
    private var reading: Job? = null
    val ready get() = read != null && read == account.self?.id
    /** The stored attempts could not be read the last time. */
    var blind = false
        private set

    /** After a restart: writes that never got an answer here are looked up, and an unknown one is mentioned once. */
    fun recover() {
        val owner = account.self?.id ?: return
        if (reading?.isActive == true) return
        reading = scope.launch {
            var unknown = 0
            val left = journal.left(owner)
            blind = left == null
            if (left == null) return@launch
            val settled = mutableListOf<Submission>()
            for ((identity, told, known, put) in left) {
                if (put) { aside[identity.target] = Unit; continue }
                if (identity.submissionId in flying) continue
                val status = status(identity)
                if (account.self?.id != owner) return@launch
                if (status in SETTLED || known) { settled += identity; continue }
                if (!told) unknown++
                if (identity.target.substringBefore(' ').lowercase() in KEPT) unsure[identity.target] = identity
                if (!told) journal.told(owner, identity)
            }
            if (account.self?.id != owner) return@launch
            read = owner
            for (identity in settled) {
                if (unsure[identity.target] == identity) unsure.remove(identity.target)
                if (!taken(identity) || reviewed(identity)) journal.close(owner, identity)
            }
            if (unknown > 0) tell("Your last action was not confirmed by Reddit")
        }
    }

    val busy get() = writes.isNotEmpty() || flying.isNotEmpty()

    fun stop() {
        writes.toList().forEach { it.cancel() }
        reading?.cancel()
        read = null
        blind = false
        unsure.clear()
        aside.clear()
        flying.clear()
    }

    companion object {
        /**
         * What may be pressed on Reddit's page. The upvote stands in the post that carries the ID, and that post says
         * whether it is on. How a post looks after a downvote was not seen yet, so everything about it stays off.
         */
        private val ENABLED = setOf(Change("votePost", 0, 1), Change("votePost", 1, 0))
        private const val TURN = "turn"
        /** What stays unsure until the reader looks: a vote, and what an earlier version sent that would exist twice when sent twice. */
        private val KEPT = setOf("votepost", "comment", "post", "message", "makefolder")
        /** The host knows how it ended, or never took it. Everything else may have reached Reddit. */
        private val SETTLED = setOf(null, "confirmed", "cancelled", "rejected")
        fun on(change: Change) = change in ENABLED
        /** What a write is for: its kind, and the thing or place on Reddit. */
        fun target(kind: String, id: String) = "$kind $id".trim().lowercase()
    }
}

/** One fact about the page the website layer is on, as soon as [fits] accepts it. */
suspend fun visit(session: Session, name: String, patience: Long, fits: (String) -> Boolean): String? = withTimeoutOrNull(patience) {
    try {
        session.observeObjects(Query(ACTION, "visit", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)).use { open ->
            open.states.mapNotNull { state -> (state as? FeedState.Rows)?.items?.singleOrNull()?.value?.optJSONObject("value")?.optString(name)?.takeIf { it.isNotEmpty() && fits(it) } }.first()
        }
    } catch (_: ClientFailure) { null }
}
