package applet

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.client.Codec
import computer.nirvana.moksha.client.WorkLedger
import computer.nirvana.moksha.sdk.BrowserLane
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import org.json.JSONObject

object Json : Codec<JSONObject> {
    override fun encode(value: JSONObject) = value.toString()
    override fun decode(json: String) = JSONObject(json)
}

/** DONE requires a fresh read of the desired state. SAME and CHANGED describe the live control before input. */
enum class Outcome { DONE, SAME, CHANGED, HELD, ABSENT, FAILED, UNSURE, EXPIRED }

/** Who the reader was when they tapped, and the proof of it that held then. It ends with that proof, and a later one does not renew it. */
class Pass(val owner: String, val proof: Long, private val expires: Long, val visible: () -> Boolean) {
    val remaining get() = (expires - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
}

/** How far a change is that has not ended. [said] tells it to a reader who asks for another one meanwhile. */
enum class Step(val word: String, val state: String, val said: String) {
    READING("Checking", "Checking on Reddit", "Still checking this item on Reddit."),
    WAITING("Queued", "Waiting to send", "A change to this item is waiting to be sent."),
    SENDING("Sending", "Sending", "This change is still being sent."),
    SENT("Sent", "Waiting for Reddit", "Waiting for Reddit to confirm your change."),
}

/** How a press ended. [message] is Reddit's own reason, and [now] is how it stands when that is not what the reader saw. */
class Ended(
    val outcome: Outcome, val message: String = "", val now: Int? = null,
    /** The matched item lacked a control or its menu closed before any choice was pressed. */
    val noChoice: Boolean = false,
)

/** A change to one kind of thing, from the state the reader saw to the one they chose. */
data class Change(val kind: String, val from: Int, val to: Int)

/** Keep a durable receipt for every command, including a command whose reply never reaches the screen. */
class Actions(
    private val app: App,
    private val session: Session,
    private val account: Account,
    private val journal: Journal,
    private val scope: CoroutineScope,
    private val desk: Desk,
    private val tell: (String) -> Unit,
) {
    /** Writes on their way. They belong to one account and end with it. */
    private val writes = mutableSetOf<Job>()
    /** Writes on their way now, by their id. */
    private val flying = mutableSetOf<String>()
    /** The attempts at something new that may or may not exist on Reddit, by what they were for. A page that shows this sees it change. */
    private val unsure = mutableStateMapOf<String, Submission>()
    /** Answered writes that the host still has to clear, by what they were for. */
    private val closing = HashMap<String, Job>()
    private val work = WorkLedger()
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

    /** One desk lease covers target preparation, final input and the independent confirmation. */
    suspend fun press(pass: Pass, change: Change, id: String, path: String, at: (Step) -> Unit = {}): Ended {
        if (!allowed(pass)) return Ended(Outcome.FAILED)
        val target = target(change.kind, id)
        unsent++
        var waiting = true
        fun leave() { if (waiting) { waiting = false; unsent-- } }
        return try {
            at(Step.WAITING)
            interaction(pass, { waiting }) {
                if (!allowed(pass)) return@interaction Ended(Outcome.FAILED)
                recall(pass, target)?.let { return@interaction Ended(Outcome.HELD, it) }
                if (!allowed(pass)) return@interaction Ended(Outcome.FAILED)
                at(Step.READING)
                // Only a direct vote can use the Home arrows. Read and change a bookmark on
                // the same post page. Never try another document after a submission.
                if (change.kind == "votePost" && id.startsWith("t3_")) {
                    val home = prepare(MAIN, pass, change, id, path, ::leave, at)
                    if (home.outcome != Outcome.ABSENT && home.outcome != Outcome.SAME &&
                        home.outcome != Outcome.CHANGED) return@interaction home
                }
                if (!allowed(pass)) return@interaction Ended(Outcome.FAILED)
                // A previously opened document can still carry the state before an earlier change.
                desk.left()
                val opened = withTimeoutOrNull(12_000) { desk.open(path) { allowed(pass) } } == true
                if (!opened || !allowed(pass)) return@interaction unavailable("page")
                prepare(ACTION, pass, change, id, path, ::leave, at)
            } ?: Ended(Outcome.EXPIRED)
        } catch (_: ClientFailure) {
            if (waiting) Ended(Outcome.FAILED, "Couldn’t check the action with Reddit. Nothing was sent.")
            else Ended(Outcome.UNSURE)
        } finally { leave() }
    }

    /** A second editor for the same parent must see the original submission in progress. */
    private val comments = mutableStateMapOf<String, Step>()
    fun sending(target: String) = comments[target]

    /** An explicit confirmation sends at most one plain comment. Never put draft text into a subscription key. */
    internal suspend fun comment(
        pass: Pass, reply: ReplyTo, text: String, current: () -> Boolean, consume: suspend () -> Boolean,
    ): CommentResult {
        val target = reply.target
        val stopped = CommentResult(Outcome.FAILED)
        if (!ready || !allowed(pass) || !current() || target in comments || !reply.valid() || !plainComment(text)) return stopped
        comments[target] = Step.WAITING
        unsent++
        var waiting = true
        fun leave() { if (waiting) { waiting = false; unsent-- } }
        fun wanted() = allowed(pass) && current()
        return try {
            interaction(pass, { waiting }) {
                if (!wanted()) return@interaction stopped
                if (recall(pass, target) != null) return@interaction CommentResult(Outcome.HELD)
                if (!wanted()) return@interaction stopped
                comments[target] = Step.READING
                desk.left()
                val opened = withTimeoutOrNull(12_000) { desk.open(reply.path, ::wanted) } == true
                if (!wanted()) return@interaction stopped
                if (!opened) return@interaction CommentResult(Outcome.ABSENT)
                val key = reply.request().put("kind", "comment").put("desk", true).put("nonce", count.incrementAndGet()).toString()
                watch(ACTION, key) { _, result, states ->
                    if (!wanted()) return@watch stopped
                    if (result?.optString("phase") != "ready") return@watch CommentResult(Outcome.ABSENT)
                    comments[target] = Step.SENDING
                    val args = JSONObject().put("key", key).put("text", text)
                    val sent = submit(ACTION, pass, target, args, command = "post", current = current) {
                        leave()
                        comments[target] = Step.SENT
                    } ?: return@watch stopped
                    var resolved = false
                    try {
                        // The site assigns the new ID. Identical words in an older row prove nothing.
                        val created = if (sent.outcome == Outcome.DONE) withTimeoutOrNull(800) {
                            states.mapNotNull { state ->
                                val value = (state as? FeedState.Rows)?.items?.singleOrNull()?.value?.optJSONObject("value")
                                value?.takeIf { it.optString("phase") == "answered" }?.optString("created")
                                    ?.takeIf { it.matches(COMMENT_ID) && it != reply.id }
                            }.first()
                        } else null
                        if (created != null && holds(pass) && consume() && holds(pass)) {
                            finish(pass, sent.identity)
                            resolved = true
                            CommentResult(Outcome.DONE, created)
                        } else CommentResult(Outcome.UNSURE)
                    } finally {
                        if (!resolved) keep(sent.identity)
                    }
                }
            } ?: CommentResult(Outcome.EXPIRED)
        } catch (_: ClientFailure) {
            if (waiting) stopped else CommentResult(Outcome.UNSURE)
        } finally {
            leave()
            comments.remove(target)
        }
    }

    /** Check only the current saved state. The reader returns before command registration or input. */
    suspend fun inspectSaved(pass: Pass, id: String, path: String, saved: Boolean): Ended = try {
        interaction(pass) {
            if (!allowed(pass)) return@interaction unavailable("changed")
            desk.left()
            val opened = withTimeoutOrNull(12_000) { desk.open(path) { allowed(pass) } } == true
            if (!opened || !allowed(pass)) return@interaction unavailable("page")
            val from = if (saved) 1 else 0
            val ready = observe(ACTION, Change(ChangeType.SAVE.kind(id), from, 1 - from), id, path, inspect = true) { _, status, _ -> status }
            val value = ready?.opt("now") as? Int
            if (!allowed(pass) || ready?.optString("phase") != "inspected" || value == null || value !in 0..1)
                return@interaction unavailable(ready?.optString("reason"))
            val note = if (ready.optBoolean("available")) "" else when (ready.optString("reason")) {
                "settling" -> " The menu was still loading."
                "missing" -> " Reddit didn’t load a menu button."
                "hidden" -> " Reddit’s menu button is hidden or disabled."
                "ambiguous" -> " More than one menu matched this item."
                "open" -> " Reddit’s menu was already open."
                "unmarked" -> " Reddit used an unfamiliar menu label."
                "unbound" -> " Reddit didn’t link a menu button to this item."
                "unnamed" -> " Reddit didn’t name the menu control."
                else -> " Reddit didn’t return the menu status."
            }
            Ended(Outcome.SAME, ChangeType.SAVE.description(value) + note, value)
        } ?: Ended(Outcome.EXPIRED, "The saved status check timed out. Check again when you’re ready.")
    } catch (_: ClientFailure) { unavailable("page") }

    private fun unavailable(reason: String?) = Ended(Outcome.ABSENT, when (reason) {
        "page" -> "Couldn’t verify this page with your account."
        "destination" -> "Reddit opened a different destination."
        "absent" -> "Reddit didn’t show a matching item and menu."
        "changed" -> "The page changed during the check."
        "state" -> "Reddit didn’t show a clear status for this item."
        "control" -> "The item matched, but its control wasn’t available."
        "busy" -> "Another change is still in progress."
        else -> "Couldn’t check this control in time."
    }, noChoice = reason == "control" || reason == "absent")

    private suspend fun <T> observe(
        context: String, change: Change, id: String, path: String, inspect: Boolean = false,
        read: suspend (String, JSONObject?, Flow<FeedState<JSONObject>>) -> T,
    ): T {
        val key = JSONObject().put("kind", change.kind).put("id", id).put("path", path)
            .put("desk", context == ACTION).put("inspect", inspect).put("from", change.from).put("value", change.to)
            .put("nonce", count.incrementAndGet()).toString()
        return watch(context, key, read)
    }

    private suspend fun <T> watch(
        context: String, key: String, read: suspend (String, JSONObject?, Flow<FeedState<JSONObject>>) -> T,
    ): T {
        val query = Query(context, if (context == MAIN) "stage" else "desk", mapOf("feedKey" to key), "account", emptyList(), "private")
        return session.observeObjects(query, Bounds(0, 1)).use { watch ->
            val ready = withTimeoutOrNull(if (context == MAIN) 2_000L else 6_000L) {
                watch.states.mapNotNull { state ->
                    when (state) {
                        is FeedState.Rows -> state.items.singleOrNull()?.value?.optJSONObject("value")
                            ?.takeIf { it.optString("phase") != "preparing" }
                        is FeedState.Failed, FeedState.Closed -> JSONObject()
                        FeedState.Loading -> null
                    }
                }.first()
            }
            read(key, ready, watch.states)
        }
    }

    private suspend fun prepare(
        context: String, pass: Pass, change: Change, id: String, path: String,
        leave: () -> Unit, at: (Step) -> Unit,
    ): Ended = observe(context, change, id, path) { key, ready, states ->
        if (!allowed(pass)) return@observe Ended(Outcome.FAILED)
        when (ready?.optString("phase")) {
            "already" -> Ended(Outcome.SAME)
            "changed" -> Ended(Outcome.CHANGED, now = ready.optInt("now"))
            "ready" -> {
                at(Step.SENDING)
                val target = target(change.kind, id)
                var refusal = "The account or page changed. Nothing was sent."
                val sent = submit(context, pass, target, JSONObject().put("key", key), refusal = { refusal = it }) {
                    leave()
                    at(Step.SENT)
                } ?: return@observe Ended(Outcome.FAILED, refusal)
                var settled = false
                try {
                    // A page can have the exact answer even if the host lost its last notification.
                    val value = if (sent.outcome == Outcome.DONE) null else withTimeoutOrNull(500) {
                        states.mapNotNull { state ->
                            (state as? FeedState.Rows)?.items?.singleOrNull()?.value?.optJSONObject("value")
                                ?.takeIf { it.optString("phase") in listOf("answered", "unsure") }
                        }.first()
                    }
                    val result = when {
                        sent.outcome != Outcome.UNSURE -> sent.outcome
                        !holds(pass) || value?.optString("phase") != "answered" -> Outcome.UNSURE
                        value.opt("accepted") == true -> Outcome.DONE
                        value.opt("accepted") == false -> Outcome.FAILED
                        else -> Outcome.UNSURE
                    }
                    if (result != Outcome.UNSURE) {
                        finish(pass, sent.identity)
                        settled = true
                    }
                    if (result == Outcome.FAILED) Ended(result, when (value?.optString("reason")) {
                        "expired" -> "The control timed out before the change. Nothing was selected."
                        "menu" -> "Couldn’t find this item’s menu options. Nothing was selected."
                        "unrecognized" -> "The menu opened, but its options weren’t recognized. Nothing was selected."
                        "choice" -> "No single matching option appeared in this menu. Nothing was selected."
                        "changed" -> "The item changed before the menu choice. Nothing was selected."
                        else -> if (sent.cancelled) "The action stopped before it could finish. Check the item’s status."
                            else "Reddit couldn’t accept the action. Check the item’s status."
                    }, noChoice = value?.opt("accepted") == false) else Ended(result)
                } finally { if (!settled) keep(sent.identity) }
            }
            else -> unavailable(ready?.optString("reason"))
        }
    }

    /**
     * Before the account changes: nothing new is sent, and what was not sent yet never is. One that is being handed over
     * gets the moment this takes. Those that Reddit has already are stored, and stay unconfirmed until the reader checks
     * them. Returns how many were not sent.
     */
    suspend fun freeze(): Int {
        frozen = true
        work.retire()
        val dropped = unsent
        withTimeoutOrNull(2_500) { while (pressing > 0) delay(50) }
        val left = writes.toList()
        left.forEach { it.cancel() }
        withTimeoutOrNull(500) { left.joinAll() }
        return dropped
    }
    /** The account stays after all. */
    fun thaw() { work.resume(); frozen = false }

    /** The reader as they are proven right now, for one tap. Null while that is not proven or the page is covered. */
    fun pass(): Pass? {
        val owner = account.self?.id ?: return null
        val page = app.visits.top
        val article = app.linked
        val stops = app.stops
        val admitted = work.admission()
        val expires = SystemClock.elapsedRealtime() + 20_000L
        return Pass(owner, account.proof.value, expires) {
            admitted() && app.visits.top === page && app.live?.account === account && app.front &&
                app.linked === article && article?.active() != false && app.focused && !app.away && !app.opening && !app.profiles.switching &&
                app.stops == stops
        }.takeIf { account.owner != null && it.proof > 0 }
    }

    /** Showing a result on the same page can outlive permission to start a new change. */
    fun visible(pass: Pass) = !frozen && holds(pass) && pass.visible()
    fun allowed(pass: Pass) = visible(pass) && pass.remaining > 0L

    /** Release a queued lease or a stale read promptly. After dispatch only the receipt can settle the result. */
    private suspend fun <T : Any> prepareUntil(
        pass: Pass, waiting: () -> Boolean, work: suspend () -> T,
    ): T? = coroutineScope {
        if (!allowed(pass)) return@coroutineScope null
        val task = async(start = CoroutineStart.LAZY) { work() }
        val expiry = launch {
            withTimeoutOrNull(pass.remaining) { snapshotFlow { visible(pass) }.first { !it } }
            if (waiting()) task.cancel()
        }
        try {
            val result = task.await()
            result.takeIf { !waiting() || allowed(pass) }
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (!waiting()) throw cancelled
            null
        } finally {
            expiry.cancel()
        }
    }

    internal suspend fun check(pass: Pass, read: suspend () -> Answer) = prepareUntil(pass, { true }, read)

    private suspend fun <T : Any> interaction(pass: Pass, waiting: () -> Boolean = { true }, work: suspend () -> T) =
        prepareUntil(pass, waiting) { desk.lane.withLock(BrowserLane.Priority.INTERACTION) { work() } }

    private suspend fun verified(pass: Pass, context: String): Boolean {
        val owner = account.owner ?: return false
        if (!allowed(pass) || !account.still(owner) || !allowed(pass)) return false
        if (context == MAIN) return true
        return context == ACTION && session.verifyAccount(ACTION) && allowed(pass) &&
            session.accountScope(ACTION) == owner && allowed(pass)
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
        if (!clearReceipt(pass, identity)) return false
        if (unsure[target] == identity) unsure.remove(target)
        return true
    }

    private class Sent(val identity: Submission, val outcome: Outcome, val cancelled: Boolean)

    /**
     * Sends one write once. Its identity is stored first, so a restart can still learn how it ended. Null when nothing was
     * sent. [leaves] is called in the step that hands it over, so until then it counts as not sent.
     */
    private suspend fun submit(
        context: String, pass: Pass, target: String, args: JSONObject,
        command: String = if (context == MAIN) "turn" else "turnItem",
        current: () -> Boolean = { true }, refusal: (String) -> Unit = {}, leaves: () -> Unit,
    ): Sent? {
        withTimeoutOrNull(2_000) { closing[target]?.join() }
        if (target in closing) {
            refusal("A previous change is still closing. Nothing was sent.")
            return null
        }
        if (!current() || !verified(pass, context) || !current()) return null
        val before = session.actionRevision(context, command, target)
        if (!allowed(pass) || !current()) return null
        val id = UUID.randomUUID().toString()
        val identity = Submission(context, command, target, id, UUID.randomUUID().toString(), before)
        val ticket = work.register(id, WorkLedger.Kind.WRITE, SystemClock.elapsedRealtime())
        flying += id
        pressing++
        var dispatched = false
        var returned = false
        try {
            if (!journal.open(pass.owner, identity)) {
                refusal("Couldn’t store a receipt on this phone. Nothing was sent.")
                return null
            }
            if (!ticket.advance(WorkLedger.Phase.RECORDED)) return null
            currentCoroutineContext().ensureActive()
            if (!allowed(pass) || !current() || !ticket.advance(WorkLedger.Phase.DISPATCHED)) return null
            dispatched = true
            leaves()
            val status = try {
                session.perform(identity, args.put("owner", pass.owner), Json).await().status
            } catch (_: ClientFailure) {
                // Missing lookup alone cannot establish that no input reached the document.
                if (holds(pass)) status(identity) else null
            }
            ticket.advance(WorkLedger.Phase.RECONCILING)
            returned = true
            return Sent(identity, when (status) {
                "confirmed" -> Outcome.DONE
                "cancelled", "rejected" -> Outcome.FAILED
                else -> Outcome.UNSURE
            }, status == "cancelled")
        } finally {
            work.release(id)
            pressing--
            if (!dispatched) {
                flying.remove(id)
                if (holds(pass)) withContext(NonCancellable) { journal.close(pass.owner, identity) }
            } else if (!returned) keep(identity)
        }
    }

    /** No answer named this write, so it stays stored as not confirmed until the reader chooses again. */
    private fun keep(identity: Submission) {
        unsure[identity.target] = identity
        flying.remove(identity.submissionId)
    }

    /** Clears an answered write. That may have to wait for the account to be proven again, which nobody should have to watch. */
    private fun finish(pass: Pass, identity: Submission) {
        val job = scope.launch {
            try {
                clearReceipt(pass, identity)
            } finally { flying.remove(identity.submissionId) }
        }
        closing[identity.target] = job
        job.invokeOnCompletion { if (closing[identity.target] === job) closing.remove(identity.target) }
    }

    /** A different recovery path may have cleared this exact entry since the last read. */
    private suspend fun clearReceipt(pass: Pass, identity: Submission): Boolean {
        if (!holds(pass)) return false
        return when (journal.know(pass.owner, identity)) {
            Journal.Result.CLEARED -> holds(pass)
            Journal.Result.FAILED -> false
            Journal.Result.STORED -> holds(pass) && reviewed(pass, identity) && holds(pass) &&
                journal.close(pass.owner, identity) && holds(pass)
        }
    }

    /** Whether the host ever took this write. One it refused was not sent, and it keeps nothing of it. */
    private suspend fun taken(identity: Submission): Boolean = try { session.lookup(identity) != null } catch (_: ClientFailure) { true }

    /** Clears a finished write, which would otherwise hold back the next one for its target. */
    private suspend fun reviewed(pass: Pass, identity: Submission): Boolean {
        repeat(6) {
            if (!holds(pass)) return false
            try {
                session.markReviewed(identity)
                return true
            } catch (_: ClientFailure) {
                if (holds(pass) && !taken(identity)) return true
            }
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
    private suspend fun recall(pass: Pass, target: String): String? {
        val owner = pass.owner
        val pending = unsure[target]
        val left = journal.left(owner)?.filter { it.identity.target == target && it.identity.submissionId !in flying }
            ?: return "Couldn’t read earlier changes on this phone. Nothing was sent."
        for (one in left) if (!one.known && (one.identity.isReply || status(one.identity) !in SETTLED)) {
            if (!holds(pass)) return "The account changed. Nothing was sent."
            // A later receipt discovered while checking the earlier one takes precedence.
            if (unsure[target] == null) unsure[target] = one.identity
            return "Check your earlier change first. Nothing was sent."
        }
        for ((identity) in left) {
            if (!clearReceipt(pass, identity)) return "Your earlier change is still being checked."
        }
        // Another recovery may already have cleared this exact receipt.
        val remaining = unsure[target] ?: return null
        if (remaining != pending) return "Check the most recent change before trying again."
        unsure.remove(target)
        return null
    }

    /** Whose stored attempts have been read. Until then nobody knows which actions are unconfirmed, and none is sent. */
    private var read by mutableStateOf<String?>(null)
    private var reading: Job? = null
    val ready get() = read != null && read == account.self?.id
    /** The stored attempts could not be read the last time. */
    var blind = false
        private set

    /** After a restart: writes that never got an answer here are looked up, and an unknown one is mentioned once. */
    fun recover() {
        val pass = pass() ?: return
        val owner = pass.owner
        if (reading?.isActive == true) return
        reading = scope.launch {
            var unknown = 0
            val left = journal.left(owner)
            blind = left == null
            if (left == null) return@launch
            val settled = mutableListOf<Submission>()
            for ((identity, told, known, put) in left) {
                if (put && !identity.isReply) { aside[identity.target] = Unit; continue }
                if (identity.submissionId in flying) continue
                val status = status(identity)
                if (!holds(pass)) return@launch
                // A confirmed reply may still have a saved draft after interrupted cleanup.
                if (known || status in SETTLED && !identity.isReply) { settled += identity; continue }
                if (!told) unknown++
                if (identity.target.substringBefore(' ').lowercase() in KEPT) unsure[identity.target] = identity
                if (!told) journal.told(owner, identity)
            }
            if (!holds(pass)) return@launch
            read = owner
            for (identity in settled) {
                if (!holds(pass)) return@launch
                if (clearReceipt(pass, identity) && unsure[identity.target] == identity) unsure.remove(identity.target)
            }
            if (unknown > 0) tell("Your last action was not confirmed by Reddit")
        }
    }


    fun stop() {
        work.invalidate()
        writes.toList().forEach { it.cancel() }
        reading?.cancel()
        read = null
        blind = false
        unsure.clear()
        aside.clear()
        comments.clear()
        flying.clear()
    }

    private val Submission.isReply get() = command == "post" && target.startsWith("comment ")

    companion object {
        private val COMMENT_ID = Regex("t1_[a-z0-9]+")
        private val KEPT = setOf("votepost", "votecomment", "savepost", "savecomment", "followpost", "followcomment",
            "membership", "comment", "post", "message", "makefolder")
        private val SETTLED = setOf("confirmed", "cancelled", "rejected")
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
