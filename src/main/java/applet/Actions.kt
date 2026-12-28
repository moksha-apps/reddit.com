package applet

import androidx.compose.runtime.mutableStateMapOf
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
import org.json.JSONArray
import org.json.JSONObject

object Json : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/** The host takes 32,768 bytes for one command. This leaves room for what it is sent along with. */
private const val SENT_MAX = 31_500

/**
 * [DONE] is a change that Reddit's reply to this very press proved, and only that can be undone. [SAME] means that
 * nothing was pressed, because it already stood so. [SEEN] means that the reply was lost and a later look found it as
 * asked for, which does not say who made it so. [CHANGED] is a wish the reader took back before Reddit answered.
 */
enum class Outcome { DONE, SAME, SEEN, FAILED, UNSURE, CHANGED;
    /** Reddit now has it as it was asked for. */
    val stands get() = this == DONE || this == SAME || this == SEEN
}

/** How a write ended. [message] is Reddit's own reason, and [result] is the id of what it made. */
class Ended(val outcome: Outcome, val message: String = "", val result: String = "") {
    /** Nothing was pressed. Everything is on Reddit's own form, and the last tap there is the reader's. */
    val filled get() = message == Actions.FILLED
}

/**
 * Everything that makes Reddit do something.
 *
 * The page first prepares one of Reddit's own controls and says whether it already stands as wanted, so nothing is
 * written twice. Only then is it pressed. A write whose answer was lost is never sent again by itself. For a switch
 * the page is asked how the control stands now. Something new, such as a comment, stays unsure until the reader says
 * that they looked, also after a restart.
 */
class Actions(private val session: Session, private val account: Account, private val journal: Journal, private val scope: CoroutineScope,
              private val tell: (String) -> Unit) {
    private class Wish(var to: Any, var job: Job?) { val done = mutableListOf<Pair<Any, (Outcome) -> Unit>>() }
    private val wishes = HashMap<String, Wish>()
    /** Writes that are not wishes. They belong to one account and end with it. */
    private val writes = mutableSetOf<Job>()
    /** Writes on their way now, by their id. */
    private val flying = mutableSetOf<String>()
    /** The attempts at something new that may or may not exist on Reddit, by what they were for. A page that shows this sees it change. */
    private val unsure = mutableStateMapOf<String, Submission>()
    /** Those of them that wait on Reddit's own form for the reader's last tap. */
    private val filled = mutableSetOf<String>()
    /** Answered writes that the host still has to clear, by what they were for. */
    private val closing = HashMap<String, Job>()
    private val lanes = mapOf(MAIN to Mutex(), ACTION to Mutex())
    private val count = AtomicLong(System.nanoTime())

    /**
     * Shows [to] at once and then brings Reddit to it with [press]. [busy] is told while an answer is awaited.
     * When it did not work out, [failed] gets the result and the last state Reddit confirmed.
     */
    fun <T : Any> wish(key: String, from: T, to: T, busy: (Boolean) -> Unit, show: (T) -> Unit, press: suspend (T) -> Ended, done: (Outcome) -> Unit = {}, failed: (Ended, T) -> Unit) {
        show(to)
        // A second tap while the first is on its way changes what is wanted. Taps back and forth cancel out.
        wishes[key]?.let { it.to = to; it.done += to to done; return }
        val wish = Wish(to, null)
        wish.done += to to done
        wishes[key] = wish
        busy(true)
        wish.job = scope.launch {
            var held = from
            var result = Ended(Outcome.SAME)
            try {
                while (wish.to != held) {
                    @Suppress("UNCHECKED_CAST") val next = wish.to as T
                    result = press(next)
                    if (!result.outcome.stands) break
                    held = next
                }
            } finally {
                if (wishes[key] === wish) wishes.remove(key)
                busy(false)
            }
            if (result.outcome == Outcome.FAILED || result.outcome == Outcome.UNSURE) failed(result, held)
            for ((wanted, answer) in wish.done) answer(if (wanted == wish.to) result.outcome else Outcome.CHANGED)
        }
    }

    /** Runs a write that outlives its page, but not the account. */
    fun go(body: suspend CoroutineScope.() -> Unit) {
        val job = scope.launch(start = CoroutineStart.LAZY, block = body)
        writes += job
        job.invokeOnCompletion { writes -= job }
        job.start()
    }

    /**
     * Prepares the control [ask] names and presses it once. [command] is `turn` for a switch, `send` for a write that
     * must not repeat, and `post` for one on the other page.
     *
     * Something new whose answer was lost keeps the next one for the same target from going out, until the reader
     * says that they [looked] for that very attempt.
     */
    suspend fun press(command: String, ask: JSONObject, text: String? = null, patience: Long = 25_000): Ended {
        val context = if (command == "post") ACTION else MAIN
        val owner = account.self?.id ?: return Ended(Outcome.FAILED)
        if (JSONObject().put("key", ask.toString()).put("text", text ?: "").toString().toByteArray().size > SENT_MAX)
            return Ended(Outcome.FAILED, "This is too long to send from here. Shorten it, or send it on Reddit’s website.")
        val kind = ask.optString("kind")
        val target = target(kind, ask.optString("id"))
        val stays = context == ACTION && kind != "flair"
        return lanes.getValue(context).withLock {
            if (!still(owner)) return@withLock Ended(Outcome.FAILED)
            if (target in unsure) return@withLock Ended(Outcome.UNSURE)
            val before = if (kind == "post") visit(session, "made", 300) { true } else null
            var ended: Ended? = null
            repeat(2) { attempt ->
                if (!still(owner)) return@withLock Ended(Outcome.FAILED)
                val key = JSONObject(ask.toString()).put("nonce", count.incrementAndGet()).toString()
                val watch = Watch()
                try {
                    session.observe(Query(context, if (context == MAIN) "stage" else "desk", mapOf("feedKey" to key), "account", emptyList(), "private"), Bounds(0, 1), watch::hear).use { open ->
                        val lost = scope.launch { open.states.first { it is FeedState.Failed || it is FeedState.Closed }; watch.ready.complete(JSONObject()) }
                        try {
                            val ready = withTimeoutOrNull(patience) { watch.ready.await() } ?: return@withLock Ended(Outcome.FAILED)
                            when (ready.optString("phase")) {
                                "already" -> return@withLock Ended(Outcome.SAME)
                                "ready" -> {
                                    val args = JSONObject().put("key", key)
                                    if (text != null) args.put("text", text)
                                    if (stays) args.put("stays", true)
                                    if (!still(owner) || !recall(owner, context, target)) return@withLock Ended(Outcome.FAILED)
                                    if (target in unsure) return@withLock Ended(Outcome.UNSURE)
                                    val sent = submit(owner, context, command, target, args) ?: return@withLock Ended(Outcome.FAILED)
                                    val outcome = sent.outcome
                                    ended = Ended(outcome)
                                    // Reddit's own reply counts, even when its page moved before the host could confirm.
                                    val said = withTimeoutOrNull(when (outcome) { Outcome.FAILED -> 300; Outcome.DONE -> 1_500; else -> 6_000 }) { watch.answer.await() }
                                    val result = when {
                                        // The filled form waits on the other page. Whether the reader sends it there is theirs to know.
                                        said?.optString("phase") == "handed" -> if (stays) Ended(Outcome.UNSURE, FILLED) else Ended(Outcome.FAILED, UNREAD)
                                        said != null -> Ended(if (said.optBoolean("accepted")) Outcome.DONE else Outcome.FAILED, said.optString("message"), said.optString("result"))
                                        outcome == Outcome.UNSURE && kind == "post" -> made(before)?.let { Ended(Outcome.DONE, result = it) } ?: Ended(outcome)
                                        else -> Ended(outcome)
                                    }
                                    ended = result
                                    if (result.outcome == Outcome.UNSURE && kind in ONCE) { if (result.filled) filled += sent.identity.attemptId; unsure[target] = sent.identity; flying.remove(sent.identity.submissionId) }
                                    else finish(owner, sent.identity)
                                    return@withLock result
                                }
                                "answered" -> return@withLock Ended(Outcome.FAILED, ready.optString("message"))
                                // Nothing was pressed, so preparing it again is safe.
                                "failed" -> when (ready.optString("reason")) {
                                    "slow" -> if (attempt > 0) return@withLock Ended(Outcome.FAILED)
                                    "unclear" -> return@withLock Ended(Outcome.FAILED, UNREAD)
                                    // A menu that belongs to no one can only be cleared with its page. The other page is opened anew by whoever asks next.
                                    "mixed" -> { if (context == MAIN) account.renew(); if (context != MAIN || attempt > 0) return@withLock Ended(Outcome.FAILED, UNREAD) }
                                    else -> return@withLock Ended(Outcome.FAILED)
                                }
                                else -> if (attempt > 0) return@withLock Ended(Outcome.FAILED)
                            }
                        } finally { lost.cancel() }
                    }
                } catch (_: ClientFailure) {
                    // Once it was pressed, it is not pressed again.
                    ended?.let { return@withLock it }
                    if (attempt > 0) return@withLock Ended(Outcome.FAILED)
                }
            }
            Ended(Outcome.FAILED)
        }
    }

    /** Whether [owner] is signed in right now, as soon as that is proven. */
    private suspend fun still(owner: String) = account.self?.id == owner && withTimeoutOrNull(20_000) { account.proof.first { it > 0 } } != null && account.self?.id == owner

    /** The new post that Reddit's form moved on to, other than the one named [before] the press. A slow connection can lose the reply, but not this. */
    private suspend fun made(before: String?): String? = visit(session, "made", 8_000) { it.startsWith("t3_") && it != before }

    /** What the prepared control says, caught as it arrives so that no step is missed. */
    private class Watch {
        val ready = CompletableDeferred<JSONObject>()
        val answer = CompletableDeferred<JSONObject>()
        fun hear(json: String): String {
            val value = JSONObject(json).optJSONObject("value") ?: return json
            when (value.optString("phase")) {
                "ready", "already", "failed" -> ready.complete(value)
                "answered", "handed" -> { answer.complete(value); ready.complete(value) }
            }
            return json
        }
    }

    /** Whether the control already stands as [ask] wants, without pressing it. Null when that cannot be read. */
    suspend fun holds(ask: JSONObject): Boolean? = lanes.getValue(MAIN).withLock {
        if (withTimeoutOrNull(20_000) { account.proof.first { it > 0 } } == null) return null
        val watch = Watch()
        try {
            session.observe(Query(MAIN, "stage", mapOf("feedKey" to JSONObject(ask.toString()).put("nonce", count.incrementAndGet()).toString()), "account", emptyList(), "private"), Bounds(0, 1), watch::hear).use {
                val now = withTimeoutOrNull(20_000) { watch.ready.await() }
                if (now?.optString("reason") == "mixed") account.renew()
                when (now?.optString("phase")) { "already" -> true; "ready" -> false; else -> null }
            }
        } catch (_: ClientFailure) { null }
    }

    /** Turns one of Reddit's switches. A lost answer is settled by looking at the switch again. */
    suspend fun turn(ask: JSONObject): Ended {
        val ended = press("turn", ask)
        if (ended.outcome != Outcome.UNSURE) return ended
        return when (holds(ask)) { true -> Ended(Outcome.SEEN); false -> Ended(Outcome.FAILED); null -> ended }
    }

    /** Gives files the reader picked to the form that is open on the other page. */
    suspend fun attach(files: List<String>, video: Boolean): Outcome {
        val owner = account.self?.id ?: return Outcome.FAILED
        if (!still(owner) || !recall(owner, ACTION, "attach")) return Outcome.FAILED
        val sent = submit(owner, ACTION, "attach", "attach", JSONObject().put("files", JSONArray(files)).put("video", video)) ?: return Outcome.FAILED
        finish(owner, sent.identity)
        return sent.outcome
    }

    /** The attempt for [target] that Reddit neither took nor refused, until the reader looked for it. */
    fun doubt(target: String): String? = unsure[target]?.attemptId

    /** Whether [attempt] was left on Reddit's form, filled in, for the reader to send. */
    fun filled(attempt: String) = attempt in filled

    /** The reader looked for [attempt] on Reddit. Only the prompt for that one goes away, and a later one stays. */
    fun looked(target: String, attempt: String) {
        val owner = account.self?.id ?: return
        val identity = unsure[target]?.takeIf { it.attemptId == attempt } ?: return
        go {
            if (!still(owner) || !reviewed(identity)) return@go tell("Couldn’t clear this yet. Try again in a moment.")
            journal.close(owner, identity)
            if (unsure[target] == identity) unsure.remove(target)
        }
    }

    private class Sent(val identity: Submission, val outcome: Outcome)

    /** Sends one write once. Its identity is stored first, so a restart can still learn how it ended. Null when nothing was sent. */
    private suspend fun submit(owner: String, context: String, command: String, target: String, args: JSONObject): Sent? {
        // The host refuses a second write for a target until the first is cleared.
        withTimeoutOrNull(5_000) { closing[target]?.join() }
        val before = try { session.actionRevision(context, command, target) } catch (_: ClientFailure) { return null }
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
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

    /**
     * Settles what an earlier run left for [target], because the host refuses another write until then. It happens
     * here and not at the start, because the page has to be signed in for it and the second page may not be open yet.
     */
    private suspend fun recall(owner: String, context: String, target: String): Boolean {
        for ((identity, told, known) in journal.left(owner)) {
            if (identity.context != context || identity.target != target || identity.submissionId in flying) continue
            val status = try { session.lookup(identity)?.status } catch (_: ClientFailure) { return false }
            if (status == "uncertain" && !known && target.substringBefore(' ') in ONCE) {
                unsure[target] = identity
                if (!told) journal.told(owner, identity)
            } else if (status == null || reviewed(identity)) journal.close(owner, identity) else return false
        }
        return true
    }

    /** After a restart: writes that never got an answer here are looked up, and an unknown one is mentioned once. */
    fun recover() {
        val owner = account.self?.id ?: return
        scope.launch {
            var unknown = 0
            for ((identity, told, known) in journal.left(owner)) {
                if (identity.submissionId in flying) continue
                val status = try { session.lookup(identity)?.status } catch (_: ClientFailure) { continue }
                if (account.self?.id != owner) return@launch
                if (status == "uncertain" && !known && !told) unknown++
                if (status == "uncertain" && !known && identity.target.substringBefore(' ') in ONCE) {
                    unsure[identity.target] = identity
                    if (!told) journal.told(owner, identity)
                } else if (status == null || reviewed(identity)) journal.close(owner, identity)
            }
            if (unknown > 0) tell("Your last action was not confirmed by Reddit")
        }
    }

    val busy get() = writes.isNotEmpty() || wishes.isNotEmpty() || flying.isNotEmpty()

    fun stop() {
        wishes.values.toList().forEach { it.job?.cancel() }
        wishes.clear()
        writes.toList().forEach { it.cancel() }
        unsure.clear()
        flying.clear()
    }

    /** What would exist twice when it is sent twice. Everything else ends the same however often it is sent. */
    companion object {
        private val ONCE = setOf("comment", "post", "message", "makeFolder")
        const val FILLED = "It is filled in on Reddit’s own form. Check it there and send it yourself."
        const val UNREAD = "Reddit’s own control couldn’t be read, so nothing was changed."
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
