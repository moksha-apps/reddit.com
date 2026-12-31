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
import computer.nirvana.moksha.sdk.Subscription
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
 * [DONE] is a change that one fitting reply of Reddit confirmed, with no second one heard. Nothing proves that it was
 * this press's own. [SAME] means that nothing was pressed, because it already stood so. [CHANGED] means that nothing was pressed, because it did not stand as the reader saw it. [HELD] means
 * that nothing was pressed, because an earlier attempt for it is not settled. [ABSENT] means that nothing was pressed, because
 * Reddit's loaded page does not show the thing. [FAILED] means that Reddit has nothing of it.
 */
enum class Outcome { DONE, SAME, CHANGED, HELD, ABSENT, FAILED, UNSURE }

/** Who the reader was when they tapped, and the proof of it that held then. It ends with that proof, and a later one does not renew it. */
class Pass(val owner: String, val proof: Long)

/** How far a change is that has not ended. [said] tells it to a reader who asks for another one meanwhile. */
enum class Step(val word: String, val state: String, val said: String) {
    READING("Checking", "Checking your vote", "Your vote is still being read. Try again in a moment."),
    WAITING("Queued", "Waiting to send", "Your last vote here is still waiting to be sent."),
    SENDING("Sending", "Sending", "Your last vote here is still being sent."),
    SENT("Sent", "Waiting for Reddit", "Reddit hasn’t confirmed your last vote here yet. Try again in a moment."),
}

/** How a press ended. [message] is Reddit's own reason, and [now] is how it stands when that is not what the reader saw. */
class Ended(val outcome: Outcome, val message: String = "", val now: Int? = null)

/** A change to one kind of thing, from the state the reader saw to the one they chose. */
data class Change(val kind: String, val from: Int, val to: Int)

/** Leave for one press: this person, on this post. */
private class Permit(val owner: String, val id: String)

/**
 * Everything that makes Reddit do something, and the one place that sends it to Reddit's page.
 *
 * Only the one press that [PERMIT] allows is ever sent, and at the moment there is none. Every other change is made by the
 * reader on Reddit's own page. The page first prepares the control and reads how it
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

    /** The presses that have not reached Reddit yet, and those that are being handed over right now. */
    private var unsent = 0
    private var pressing = 0
    /** Nothing more is sent, because the account is about to change. */
    private var frozen = false

    /**
     * Prepares the control for [change] of the thing [id] and presses it once. Nothing is sent for a change that is off.
     * Only the preparing and the press need Reddit's page for themselves, so the next one goes out while this one still
     * waits for its answer. [path] is the thing's own address, and [at] hears how far it is. [pass] is from the tap itself. Once it ends, nothing is sent for that tap any more.
     */
    suspend fun press(pass: Pass, change: Change, id: String, path: String, at: (Step) -> Unit = {}): Ended {
        if (!opens(change, id) || !holds(pass)) return Ended(Outcome.FAILED)
        unsent++
        var waits = true
        fun left() { if (waits) { waits = false; unsent-- } }
        var flight: Flight? = null
        try {
            at(Step.WAITING)
            val unsent = lane.withLock {
                at(Step.SENDING)
                send(pass, change, id, path, ::left) { flight = it }
            }
            val gone = flight ?: return unsent
            at(Step.SENT)
            val said = withTimeoutOrNull(ANSWER) { gone.watch.answer.await() }
            if (said?.optString("phase") != "answered") return Ended(Outcome.UNSURE)
            gone.settled = true
            finish(pass.owner, gone.identity)
            return Ended(if (said.optBoolean("accepted")) Outcome.DONE else Outcome.FAILED, said.optString("message"))
        } finally {
            left()
            flight?.let { it.watch.close(); if (!it.settled) keep(it.identity) }
        }
    }

    /** A press that Reddit's page took, with the watch that hears how it ended. */
    private class Flight(val identity: Submission, val watch: Watch, var settled: Boolean = false)

    /** Looks for the control and presses it. What went out is handed to [gone]. Otherwise it returns why nothing did. */
    private suspend fun send(pass: Pass, change: Change, id: String, path: String, leaves: () -> Unit, gone: (Flight) -> Unit): Ended {
        val target = target(change.kind, id)
        repeat(2) {
            if (frozen) return Ended(Outcome.FAILED, SWITCHING)
            if (!holds(pass)) return Ended(Outcome.FAILED)
            val watch = try { Watch(change, id, path).also { it.start() } } catch (_: ClientFailure) { return@repeat }
            var kept = false
            try {
                val ready = withTimeoutOrNull(25_000) { watch.ready.await() }
                if (!holds(pass)) return Ended(Outcome.FAILED)
                when (ready?.optString("phase")) {
                    "already" -> return Ended(Outcome.SAME)
                    "changed" -> return Ended(Outcome.CHANGED, now = ready.getInt("now"))
                    "ready" -> {
                        recall(pass.owner, target)?.let { return Ended(Outcome.HELD, it) }
                        // The leave ends here, whatever becomes of the press.
                        if (!opens(change, id)) return Ended(Outcome.FAILED)
                        spent = true
                        if (!journal.spend("permit ${pass.owner} $id")) return Ended(Outcome.FAILED)
                        val sent = submit(pass, target, JSONObject().put("key", watch.key), leaves) ?: return Ended(Outcome.FAILED, if (frozen) SWITCHING else "")
                        if (sent.outcome == Outcome.FAILED) { finish(pass.owner, sent.identity); return Ended(Outcome.FAILED) }
                        kept = true
                        gone(Flight(sent.identity, watch))
                        return Ended(Outcome.UNSURE)
                    }
                    // Nothing was pressed, so preparing it again is safe.
                    "failed" -> when (ready.optString("reason")) {
                        "slow" -> Unit
                        "absent" -> return Ended(Outcome.ABSENT)
                        else -> return Ended(Outcome.FAILED)
                    }
                }
            } finally { if (!kept) watch.close() }
        }
        return Ended(Outcome.FAILED)
    }

    /**
     * Watches one control, from preparing it to its answer. What it says is caught as it arrives, so that no step is
     * missed. A page that goes away ends both, because its next one knows nothing of this press.
     */
    private inner class Watch(change: Change, id: String, path: String) {
        val key = JSONObject().put("kind", change.kind).put("id", id).put("path", path).put("from", change.from).put("value", change.to).put("nonce", count.incrementAndGet()).toString()
        val ready = CompletableDeferred<JSONObject>()
        val answer = CompletableDeferred<JSONObject>()
        private var open: Subscription<String>? = null
        private var lost: Job? = null

        suspend fun start() {
            val feed = session.observe(Query(MAIN, "stage", mapOf("feedKey" to key), "account", emptyList(), "private"), Bounds(0, 1), ::hear)
            open = feed
            lost = scope.launch { feed.states.first { it is FeedState.Failed || it is FeedState.Closed }; ready.complete(JSONObject()); answer.complete(JSONObject()) }
        }

        private fun hear(json: String): String {
            val value = JSONObject(json).optJSONObject("value") ?: return json
            when (value.optString("phase")) {
                "ready", "already", "changed", "failed" -> ready.complete(value)
                "answered", "unsure" -> answer.complete(value)
            }
            return json
        }
        fun close() { lost?.cancel(); open?.close() }
    }

    /**
     * Before the account changes: nothing new is sent, and what was not sent yet never is. One that is being handed over
     * gets the moment this takes. Those that Reddit has already are stored, and stay unconfirmed until the reader checks
     * them. Returns how many were not sent.
     */
    suspend fun freeze(): Int {
        frozen = true
        val dropped = unsent
        withTimeoutOrNull(2_500) { while (pressing > 0) delay(50) }
        val left = writes.toList()
        left.forEach { it.cancel() }
        withTimeoutOrNull(500) { left.joinAll() }
        return dropped
    }
    /** The account stays after all. */
    fun thaw() { frozen = false }

    /** The reader as they are proven right now, for one tap. Null while that is not proven or the page is covered. */
    fun pass(): Pass? {
        val owner = account.self?.id ?: return null
        return Pass(owner, account.proof.value).takeIf { it.proof > 0 && !account.covered }
    }
    /** Whether the very proof of [pass] still holds, without a gap since the tap. */
    fun holds(pass: Pass) = account.self?.id == pass.owner && !account.covered && account.proof.value == pass.proof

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

    /**
     * The reader saw on Reddit how it stands after [attempt], which could not be confirmed. So the question is over, and
     * the next change of [target] can be sent. Only for a state that is the same however often it is set, like a vote.
     * The question stays until this phone has stored that it is over.
     */
    suspend fun checked(pass: Pass, target: String, attempt: String): Boolean {
        val identity = unsure[target]?.takeIf { it.attemptId == attempt } ?: return true
        if (!holds(pass) || !reviewed(identity) || !holds(pass) || !journal.close(pass.owner, identity)) return false
        if (unsure[target] == identity) unsure.remove(target)
        return true
    }

    /** The leave was used, or is being used. */
    private var spent by mutableStateOf(false)
    /** Whether this very change may be pressed for the person who is signed in. Otherwise it leads to Reddit at once. */
    fun opens(change: Change, id: String) = change == UPVOTE && !spent && PERMIT?.let { it.id == id && it.owner == account.self?.id } == true

    private class Sent(val identity: Submission, val outcome: Outcome)

    /**
     * Sends one write once. Its identity is stored first, so a restart can still learn how it ended. Null when nothing was
     * sent. [leaves] is called in the step that hands it over, so until then it counts as not sent.
     */
    private suspend fun submit(pass: Pass, target: String, args: JSONObject, leaves: () -> Unit): Sent? {
        // The host refuses a second write for a target until the first is cleared.
        withTimeoutOrNull(5_000) { closing[target]?.join() }
        val before = try { session.actionRevision(MAIN, TURN, target) } catch (_: ClientFailure) { return null }
        val identity = Submission(MAIN, TURN, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        if (frozen || !holds(pass)) return null
        flying += identity.submissionId
        pressing++
        var known = false
        var left = false
        val status = try {
            // Storing it can take a while. The account may be on its way out by now, or its proof may have ended meanwhile.
            if (!journal.open(pass.owner, identity) || frozen || !holds(pass)) return null
            currentCoroutineContext().ensureActive()
            left = true
            leaves()
            // Without `until`, the host answers right after the press and has it as not confirmed.
            val status = try { session.perform(identity, args.put("owner", pass.owner), Json).await().status } catch (_: ClientFailure) {
                if (taken(identity)) "uncertain" else "rejected"
            }
            known = true
            status
        } finally {
            pressing--
            if (!left) {
                // Never handed over, so nothing of it stays.
                flying.remove(identity.submissionId)
                withContext(NonCancellable) { journal.close(pass.owner, identity) }
            }
            // Stopped halfway: it may have been pressed.
            else if (!known) keep(identity)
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
     * until then. An unconfirmed attempt stays until the reader checked it. Null when the way is free, or else why nothing may be sent. Then nothing stored has changed.
     */
    private suspend fun recall(owner: String, target: String): String? {
        val left = journal.left(owner)?.filter { it.identity.context == MAIN && it.identity.target == target && it.identity.submissionId !in flying }
            ?: return "Couldn’t read your earlier votes on this phone, so nothing was sent."
        for (one in left) if (!one.known && status(one.identity) !in SETTLED) {
            unsure[target] = one.identity
            return "Reddit didn’t confirm an earlier vote here, so nothing was sent. Use “Check vote” first."
        }
        for ((identity) in left) {
            if (taken(identity) && !reviewed(identity) || !journal.close(owner, identity)) return "Your earlier vote here is still being settled. Try again in a moment."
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
         * The one press on Reddit's page that is allowed: none for now, so every vote is given on Reddit itself. A trial
         * that somebody watches can name one person and one post here. It is good for one upvote, once.
         */
        private val PERMIT: Permit? = null
        /** The upvote of a post without a vote, the only change whose control was ever seen there. */
        val UPVOTE = Change("votePost", 0, 1)
        private const val TURN = "turn"
        /** Reddit's page judges a press after eight seconds. */
        private const val ANSWER = 9_000L
        private const val SWITCHING = "The account is being changed, so nothing was sent."
        /** What stays unsure until the reader looks: a vote, and what an earlier version sent that would exist twice when sent twice. */
        private val KEPT = setOf("votepost", "comment", "post", "message", "makefolder")
        /** The host knows how it ended, or never took it. Everything else may have reached Reddit. */
        private val SETTLED = setOf(null, "confirmed", "cancelled", "rejected")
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
