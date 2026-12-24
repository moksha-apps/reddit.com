package applet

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

/** [CHANGED] is a wish the reader took back before Reddit answered. */
enum class Outcome { DONE, FAILED, UNSURE, CHANGED }

/** How a write ended. [message] is Reddit's own reason, and [result] is the id of what it made. */
class Ended(val outcome: Outcome, val message: String = "", val result: String = "")

/**
 * Everything that makes Reddit do something.
 *
 * The page first prepares one of Reddit's own controls and says whether it already stands as wanted, so nothing is
 * written twice. Only then is it pressed. A write whose answer was lost is never sent again: the page is asked how
 * the control stands now, and when that says nothing either, the reader is told.
 */
class Actions(private val session: Session, private val account: Account, private val journal: Journal, private val scope: CoroutineScope,
              private val tell: (String) -> Unit) {
    private class Wish(var to: Any, var job: Job?) { val done = mutableListOf<Pair<Any, (Outcome) -> Unit>>() }
    private val wishes = HashMap<String, Wish>()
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
            var result = Ended(Outcome.DONE)
            try {
                while (wish.to != held) {
                    @Suppress("UNCHECKED_CAST") val next = wish.to as T
                    result = press(next)
                    if (result.outcome != Outcome.DONE) break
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

    /** Prepares the control [ask] names and presses it once. [command] is `turn` for a switch, `send` for a write that must not repeat, and `post` for one on the other page. */
    suspend fun press(command: String, ask: JSONObject, text: String? = null, patience: Long = 25_000): Ended {
        val context = if (command == "post") ACTION else MAIN
        return lanes.getValue(context).withLock {
            repeat(2) { attempt ->
                val owner = account.self?.id ?: return@withLock Ended(Outcome.FAILED)
                if (context == MAIN && withTimeoutOrNull(20_000) { account.proof.first { it > 0 } } == null) return@withLock Ended(Outcome.FAILED)
                val key = JSONObject(ask.toString()).put("nonce", count.incrementAndGet()).toString()
                val watch = Watch()
                try {
                    session.observe(Query(context, if (context == MAIN) "stage" else "desk", mapOf("feedKey" to key), "account", emptyList(), "private"), Bounds(0, 1), watch::hear).use { open ->
                        val lost = scope.launch { open.states.first { it is FeedState.Failed || it is FeedState.Closed }; watch.ready.complete(JSONObject()) }
                        try {
                            val ready = withTimeoutOrNull(patience) { watch.ready.await() } ?: return@withLock Ended(Outcome.FAILED)
                            when (ready.optString("phase")) {
                                "already" -> return@withLock Ended(Outcome.DONE)
                                "ready" -> {
                                    val args = JSONObject().put("key", key)
                                    if (text != null) args.put("text", text)
                                    val outcome = submit(context, command, "${ask.optString("kind")} ${ask.optString("id")}".trim(), args)
                                    // Reddit's own reply counts, even when its page moved before the host could confirm.
                                    val said = if (outcome == Outcome.FAILED && !watch.answer.isCompleted) null else withTimeoutOrNull(if (outcome == Outcome.DONE) 1_500 else 6_000) { watch.answer.await() }
                                    return@withLock when {
                                        said != null -> Ended(if (said.optBoolean("accepted")) Outcome.DONE else Outcome.FAILED, said.optString("message"), said.optString("result"))
                                        outcome == Outcome.UNSURE && ask.optString("kind") == "post" -> made()?.let { Ended(Outcome.DONE, result = it) } ?: Ended(outcome)
                                        else -> Ended(outcome)
                                    }
                                }
                                "answered" -> return@withLock Ended(Outcome.FAILED, ready.optString("message"))
                                // Nothing was pressed, so preparing it again is safe.
                                "failed" -> if (ready.optString("reason") != "slow" || attempt > 0) return@withLock Ended(Outcome.FAILED)
                                else -> if (attempt > 0) return@withLock Ended(Outcome.FAILED)
                            }
                        } finally { lost.cancel() }
                    }
                } catch (_: ClientFailure) { if (attempt > 0) return@withLock Ended(Outcome.FAILED) }
            }
            Ended(Outcome.FAILED)
        }
    }

    /** The new post that Reddit's form moved on to. A slow connection can lose the reply, but not this. */
    private suspend fun made(): String? = visit(session, "made", 8_000) { it.startsWith("t3_") }

    /** What the prepared control says, caught as it arrives so that no step is missed. */
    private class Watch {
        val ready = CompletableDeferred<JSONObject>()
        val answer = CompletableDeferred<JSONObject>()
        fun hear(json: String): String {
            val value = JSONObject(json).optJSONObject("value") ?: return json
            when (value.optString("phase")) {
                "ready", "already", "failed" -> ready.complete(value)
                "answered" -> { answer.complete(value); ready.complete(value) }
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
                when (withTimeoutOrNull(20_000) { watch.ready.await() }?.optString("phase")) { "already" -> true; "ready" -> false; else -> null }
            }
        } catch (_: ClientFailure) { null }
    }

    /** Turns one of Reddit's switches. A lost answer is settled by looking at the switch again. */
    suspend fun turn(ask: JSONObject): Ended {
        val ended = press("turn", ask)
        if (ended.outcome != Outcome.UNSURE) return ended
        return when (holds(ask)) { true -> Ended(Outcome.DONE); false -> Ended(Outcome.FAILED); null -> ended }
    }

    /** Gives files the reader picked to the form that is open on the other page. */
    suspend fun attach(files: List<String>, video: Boolean): Outcome = submit(ACTION, "attach", "attach", JSONObject().put("files", JSONArray(files)).put("video", video))

    /** Sends one write once. Its identity is stored first, so a restart can still learn how it ended. */
    private suspend fun submit(context: String, command: String, target: String, args: JSONObject): Outcome {
        val owner = account.self?.id ?: return Outcome.FAILED
        val before = try { session.actionRevision(context, command, target) } catch (_: ClientFailure) { return Outcome.FAILED }
        val identity = Submission(context, command, target, UUID.randomUUID().toString(), UUID.randomUUID().toString(), before)
        if (!journal.open(owner, identity)) return Outcome.FAILED
        val status = try { session.perform(identity, args.put("owner", owner), Json).await().status } catch (_: ClientFailure) { "uncertain" }
        val outcome = when (status) {
            "confirmed" -> Outcome.DONE
            "cancelled", "rejected" -> Outcome.FAILED
            else -> Outcome.UNSURE
        }
        // Clearing it may have to wait for the account to be proven again, which nobody should have to watch.
        scope.launch { if (reviewed(identity)) journal.close(owner, identity) }
        return outcome
    }

    /** Clears a finished write, which would otherwise hold back the next one for its target. */
    private suspend fun reviewed(identity: Submission): Boolean {
        repeat(20) {
            if (runCatching { session.markReviewed(identity) }.isSuccess) return true
            delay(150)
        }
        return false
    }

    /** After a restart: writes that never got an answer here are looked up once, and only an unknown one is mentioned. */
    fun recover() {
        val owner = account.self?.id ?: return
        scope.launch {
            var unknown = 0
            for (identity in journal.left(owner)) {
                val status = try { session.lookup(identity)?.status } catch (_: ClientFailure) { continue }
                if (status == "uncertain") unknown++
                runCatching { session.markReviewed(identity) }
                journal.close(owner, identity)
            }
            if (unknown > 0) tell("Your last action was not confirmed by Reddit")
        }
    }

    fun stop() {
        wishes.values.forEach { it.job?.cancel() }
        wishes.clear()
    }
}

/** One fact about the page the website layer is on, as soon as [fits] accepts it. */
suspend fun visit(session: Session, name: String, patience: Long, fits: (String) -> Boolean): String? = withTimeoutOrNull(patience) {
    try {
        session.observe(Query(ACTION, "visit", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)) { JSONObject(it) }.use { open ->
            open.states.mapNotNull { state -> (state as? FeedState.Rows)?.items?.singleOrNull()?.value?.optJSONObject("value")?.optString(name)?.takeIf { it.isNotEmpty() && fits(it) } }.first()
        }
    } catch (_: ClientFailure) { null }
}
