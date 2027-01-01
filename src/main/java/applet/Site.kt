package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

/** The reading page stays at home for private reads. Guests can open the public Popular page here. */
const val MAIN = "main"
/** The page for what needs a real address: a new post, a comment, and Reddit itself when it is shown. */
const val ACTION = "action"

fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")

/** The addresses Reddit's own pages use for their lists. */
object Site {
    const val ORIGIN = "https://www.reddit.com"
    const val CREATE_COMMUNITY = "/subreddits/create"
    const val POPULAR = "/r/popular/"
    fun community(name: String, sort: String, time: String) = "/svc/shreddit/community-more-posts/$sort/?name=${encoded(name)}" + if (time.isEmpty()) "" else "&t=$time"
    /** [path] is `/user/<who>/m/<feed>`. */
    fun custom(path: String, sort: String, time: String) = path.trim('/').split('/').let { "/svc/shreddit/feeds/custom-feed?curator=${encoded(it[1])}&feedName=${encoded(it[3])}&sort=$sort" } + if (time.isEmpty()) "" else "&t=$time"
    fun thread(sub: String, id: String, sort: String) = "/svc/shreddit/comments/r/${encoded(sub)}/$id?render-mode=partial" + if (sort.isEmpty()) "" else "&sort=$sort"
    fun branch(sub: String, id: String, comment: String) = "/svc/shreddit/comments/r/${encoded(sub)}/$id/${if (comment.startsWith("t1_")) comment else "t1_$comment"}?render-mode=partial"
    fun search(text: String, type: String, sort: String, time: String, inside: String) =
        (if (inside.isEmpty()) "/svc/shreddit/search/" else "/svc/shreddit/r/${encoded(inside)}/search/") + "?q=${encoded(text)}&type=$type" +
            (if (sort.isEmpty()) "" else "&sort=$sort") + if (time.isEmpty()) "" else "&t=$time"
    fun user(name: String, part: String = "") = "/user/${encoded(name)}/" + if (part.isEmpty()) "" else "$part/"
    const val NOTIFICATIONS = "/svc/shreddit/notifications-inbox-content/20/route"
}

/** What the page answered to one ask. [next] asks for what follows and is empty at the end. */
class Answer(val status: String, val head: JSONObject, val rows: List<Row>, val next: String) {
    val good get() = status == "ok" || status == "empty"
    val code get() = head.optInt("code")
}

/** Asks the page to read something from Reddit. A read changes nothing there, so it may run again. */
class Reader(private val session: Session, private val account: Account) {
    private val count = AtomicLong(System.nanoTime())

    /** Asks Reddit for one thing. Nothing more is asked, and no answer counts, once it is not [wanted] any more. */
    suspend fun read(kind: String, vararg fields: Pair<String, Any>, wanted: () -> Boolean = { true }, early: ((Answer) -> Unit)? = null): Answer {
        val ask = JSONObject().put("kind", kind)
        for ((name, value) in fields) ask.put(name, value)
        val guest = account.phase == Phase.GUEST
        if (kind == "popular") {
            if (!guest) return UNAVAILABLE
            account.openPopular()
        }
        return if (guest) withTimeoutOrNull(8_000) {
            if (account.connection.first { it != ReaderState.WAITING } == ReaderState.CONNECTED &&
                account.guestReadable && (kind != "popular" || account.onPopular))
                collect(ask, true, wanted, early) else UNAVAILABLE
        } ?: UNAVAILABLE else collect(ask, false, wanted, early)
    }

    private suspend fun collect(ask: JSONObject, guest: Boolean, wanted: () -> Boolean, early: ((Answer) -> Unit)?): Answer {
        // A browser move can restore the same account under a different proof. Keep every chunk and
        // continuation in the authorization lifetime that started this read, including partial results.
        val owner = account.self?.id
        val proof = account.stand ?: return if (guest) UNAVAILABLE else FAILED
        if (!guest && (owner == null || account.phase != Phase.READY)) return FAILED
        fun active() = wanted() && proof == account.stand && owner == account.self?.id && guest == account.guestReadable
        var first: Answer? = null
        val rows = ArrayList<Row>()
        var failures = 0
        while (failures < 3) {
            if (!active()) return FAILED
            val preview = early?.takeIf { first == null }?.let { emit -> { part: Answer -> if (active()) emit(part) } }
            val answer = once(if (guest) "guest" else "list", ask.put("nonce", count.incrementAndGet()).toString(), preview)
            if (!active()) return FAILED
            if (answer == null) {
                if (guest) return UNAVAILABLE
                failures++
                delay(150)
                continue
            }
            val start = first ?: answer.also { first = it }
            // What did not fit one answer waits on the page.
            if (!answer.good) return answer
            rows += answer.rows
            if (!answer.next.startsWith("rest:")) return Answer(start.status, start.head, rows, answer.next)
            ask.put("at", answer.next)
        }
        return CHANNEL
    }

    private suspend fun once(feed: String, key: String, early: ((Answer) -> Unit)?): Answer? {
        val query = if (feed == "guest") Query(MAIN, feed, mapOf("feedKey" to key), "memory", emptyList(), "memory")
        else Query(MAIN, feed, mapOf("feedKey" to key), "account", emptyList(), "private")
        return try {
            val result = withTimeoutOrNull(35_000) {
                session.observeObjects(query, Bounds(0, 256)).use { watch ->
                    var told = false
                    watch.states.combine(account.connection) { state, connection ->
                        if (feed == "guest" && connection != ReaderState.CONNECTED) return@combine Read(UNAVAILABLE, true)
                        when (state) {
                            is FeedState.Rows -> state.items.firstOrNull()?.takeIf { state.items.size.toLong() >= state.total.toLong() }?.let { top ->
                                val head = top.value
                                val done = head.optBoolean("done")
                                // A long answer comes in pieces, and only the last one is marked complete.
                                if (done && !state.complete) return@combine null
                                if (!done && (early == null || told)) return@combine null
                                Read(Answer(head.optString("status"), head, state.items.drop(1).mapNotNull { row(it.value) }, head.optString("next")), done)
                            }
                            is FeedState.Failed, FeedState.Closed -> Read(null, true)
                            FeedState.Loading -> null
                        }
                    }.flowOn(Dispatchers.Default).filterNotNull().onEach { if (!it.done && it.answer != null) { told = true; early?.invoke(it.answer) } }.first { it.done }
                }
            } ?: return TIMEOUT
            // A closed subscription can be replaced under the same proof. Preserve the distinction
            // between a dropped channel and a slow website so a Retry can recover the correct read.
            result.answer
        } catch (_: ClientFailure) { null }
    }

    private class Read(val answer: Answer?, val done: Boolean)

    companion object {
        val FAILED = Answer("error", JSONObject(), emptyList(), "")
        private val CHANNEL = Answer("channel", JSONObject(), emptyList(), "")
        private val TIMEOUT = Answer("timeout", JSONObject(), emptyList(), "")
        val UNAVAILABLE = Answer("unavailable", JSONObject(), emptyList(), "")
    }
}
