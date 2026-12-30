package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/** What can change about a post or a comment while it is on screen. Every place that shows it reads the same one. */
@Stable
class Held(val id: String) {
    /** 1 for up, -1 for down, 0 for none, or null while Reddit has not said. */
    var vote by mutableStateOf<Int?>(null)
    var score by mutableLongStateOf(0)
    var saved by mutableStateOf(false)
    var followed by mutableStateOf(false)
    /** The writer hears about replies to it. */
    var replies by mutableStateOf(false)
    /** The warnings Reddit has for it: yes, no, or null while Reddit has not said. What is not known stays covered. */
    var nsfw by mutableStateOf<Boolean?>(null)
    var spoiler by mutableStateOf<Boolean?>(null)
    val known get() = nsfw != null && spoiler != null
    /** Takes what Reddit says now. A yes counts at once. A no counts when it is [fresh], or when nothing was known. */
    fun warned(nsfw: Boolean?, spoiler: Boolean?, fresh: Boolean) {
        fun next(now: Boolean?, said: Boolean?) = if (said == null || said == false && now != null && !fresh) now else said
        this.nsfw = next(this.nsfw, nsfw)
        this.spoiler = next(this.spoiler, spoiler)
    }
    /** What to call it where only its title would show. */
    fun named(title: String) = if (nsfw == true) "Adult post" else if (spoiler == true) "Spoiler" else title
    /** An ad the reader does not want to see on this phone. */
    var gone by mutableStateOf(false)
    /** The reader changed the vote here, so its number rolls. */
    var touched by mutableStateOf(false)
    /** How far the reader's last vote is, or null when none is under way. */
    var step by mutableStateOf<Step?>(null)
    internal var at = 0L
    /** Its address on Reddit, for what only Reddit's own page can do. */
    internal var path = ""
}

/** What the reader has with the community or person [id]. A name can pass to somebody else, and then this starts anew. */
@Stable
class Tie(val name: String, internal var id: String, private val scope: CoroutineScope) {
    private data class Facts(val joined: Boolean? = null, val favorite: Boolean? = null, val muted: Boolean? = null, val blocked: Boolean? = null, val level: String = "", val at: Long = 0)
    private var facts by mutableStateOf(Facts())
    private var expiry: Job? = null
    /** What Reddit said counts for a while. After that nothing is known until it is read again. */
    private val now get() = if (System.currentTimeMillis() - facts.at < LIFE) facts else NOTHING
    val joined get() = now.joined
    val favorite get() = now.favorite
    val muted get() = now.muted
    val blocked get() = now.blocked
    val level get() = now.level

    /** Takes over what an answer says. What it leaves out is not known any more. */
    internal fun take(joined: Boolean? = null, favorite: Boolean? = null, muted: Boolean? = null, blocked: Boolean? = null, level: String = "") {
        facts = Facts(joined, favorite, muted, blocked, level, System.currentTimeMillis())
        expiry?.cancel()
        expiry = scope.launch { delay(LIFE); forget() }
    }
    /** Takes over only what a list says. The rest stays as it was known, and no longer than it would have. */
    internal fun add(joined: Boolean?, favorite: Boolean?, muted: Boolean?) {
        if (joined == null && favorite == null && muted == null) return
        val old = now
        // Only a member can have it as a favorite.
        val star = if (joined == false) false else favorite ?: old.favorite
        if (old === NOTHING) take(joined, star, muted) else facts = old.copy(joined = joined ?: old.joined, favorite = star, muted = muted ?: old.muted)
    }
    /** The clock above stands still while the phone sleeps. */
    internal fun check() { if (facts.at > 0 && now === NOTHING) forget() }
    /** Something may have changed on Reddit's own page. */
    internal fun forget() { facts = NOTHING }

    private companion object { const val LIFE = 10 * 60_000L; val NOTHING = Facts() }
}

internal val COMMUNITY_ID = Regex("t5_[a-z0-9]+")

/** The state of everything shown, the vote that can be given here, and the way to Reddit for every other change. */
class Marks(private val app: App, private val live: Live) {
    private val held = HashMap<String, Held>()
    private val ties = HashMap<String, Tie>()
    /** The communities the reader is in, as the last complete answer named them, and when that was. */
    private var member: Pair<Set<String>, Long>? = null
    /** Reads again what the reader went to Reddit to change. */
    private var review: (suspend () -> Unit)? = null
    val asks = Asks(live)

    fun of(id: String) = held.getOrPut(id) { Held(id) }
    fun community(name: String, id: String = "") = tie("r/${name.lowercase()}", name, id) { one ->
        member?.takeIf { System.currentTimeMillis() - it.second < 60_000 }?.let { one.take(joined = name.lowercase() in it.first) }
    }
    fun person(name: String, id: String = "") = tie("u/${name.lowercase()}", name, id) {}
    private fun tie(key: String, name: String, id: String, start: (Tie) -> Unit): Tie {
        val old = ties[key]
        if (old != null && (id.isEmpty() || old.id.isEmpty() || old.id == id)) return old.also { if (id.isNotEmpty()) it.id = id }
        return Tie(name, id, live.scope).also { start(it); ties[key] = it }
    }
    /** The reader is back in the applet, and some of this may have grown old meanwhile. */
    fun check() = ties.values.forEach { it.check() }
    fun clear() { asks.stop(); held.clear(); ties.clear(); member = null; review = null }

    /** Takes over what Reddit says now, but not over what the reader changed a moment ago, unless it is [sure] to be newer. */
    fun take(rows: List<applet.Row>, sure: Boolean = false) {
        val now = System.currentTimeMillis()
        fun fresh(one: Held) = sure || one.step == null && now - one.at > 30_000
        for (row in rows) when (row) {
            is Post -> of(row.id).let {
                it.path = row.path
                it.warned(row.nsfw, row.spoiler, fresh(it))
                row.cross?.takeIf { first -> first.id.isNotEmpty() }?.let { first -> of(first.id).let { one -> one.warned(first.nsfw, first.spoiler, fresh(one)) } }
                if (fresh(it)) { it.vote = row.vote; it.score = row.score; it.saved = row.saved; it.followed = row.followed; it.replies = row.replies; it.touched = false }
            }
            is Remark -> of(row.id).let { it.path = row.path; if (fresh(it)) { it.vote = row.vote; it.score = row.score; it.saved = row.saved; it.followed = row.followed; it.replies = row.replies; it.touched = false } }
            is Said -> of(row.id).let { it.path = row.path; if (fresh(it)) { it.vote = row.vote; it.score = row.score } }
            // Search does not say how the reader stands to a post, so that is not known any more. A known warning stays.
            is Found -> of(row.id).let {
                it.path = row.path
                it.warned(row.nsfw, row.spoiler, fresh(it))
                if (fresh(it)) { it.vote = null; it.score = row.score; it.saved = false; it.followed = false; it.replies = false; it.touched = false }
            }
            is About -> community(row.name, row.id).take(row.joined, row.favorite, row.muted, level = row.level)
            is Community -> community(row.name, row.id).add(row.joined, row.favorite, row.muted)
            is Profile -> person(row.name, row.id).take(joined = row.followed, blocked = row.blocked)
            else -> Unit
        }
    }

    /** Takes what a copy on this phone says about posts that nothing newer is known of. */
    fun keep(rows: List<applet.Row>) = take(rows.filter { it.id !in held })

    /** Takes the whole list of the reader's communities. Whatever it does not name is not joined, also when it is empty. */
    fun members(all: List<Community>) {
        val names = all.mapTo(HashSet()) { it.name.lowercase() }
        member = names to System.currentTimeMillis()
        for ((key, tie) in ties) if (key.startsWith("r/") && key.drop(2) !in names) tie.take(joined = false, favorite = false)
        for (one in all) community(one.name, one.id).take(true, one.favorite)
    }

    /** Asks for the warnings of a post on screen that came without them. It stays covered until Reddit tells, or the reader shows it. Nothing is asked while it can't be [seen]. */
    suspend fun look(id: String, seen: () -> Boolean) {
        if (!POST.matches(id)) return
        snapshotFlow { seen() && app.front && !app.away && !app.unproven }.takeWhile { !of(id).known }.collectLatest { shown ->
            while (shown && !of(id).known) {
                asks.ask("post", id) { answer -> take(answer.rows.filter { it.id == id }) }
                if (!of(id).known) delay(asks.rest("post", id))
            }
        }
    }

    /** Reads one community while its row is on screen. */
    suspend fun about(name: String) { asks.ask("community", name) { take(it.rows) } }

    /**
     * [way] is 1 for up and -1 for down. An arrow that can't be pressed from here opens the post on Reddit. Only a tap on
     * the arrow of a card, [tapped], ever can, never a swipe. When the vote is not known, it is read first. After a vote that
     * Reddit did not confirm a tap only checks it. Which votes those are has to be read first.
     */
    fun vote(id: String, way: Int, tapped: Boolean = false) = app.member("vote") {
        val one = of(id)
        one.step?.let { return@member app.tell(it.said) }
        if (!POST.matches(id)) return@member item(id, "vote", "Vote on Reddit")
        val attempt = live.actions.doubt(Actions.target("votePost", id))
        if (attempt == null && !(tapped && way > 0 && here(id))) return@member item(id, "vote", "Vote on Reddit")
        if (!live.actions.ready) {
            val why = if (live.actions.blind) "Couldn’t read your earlier votes on this phone, so nothing was sent. You can vote on Reddit."
                else "Still checking your last votes, so nothing was sent. Try again in a moment."
            live.actions.recover()
            return@member app.tell(why, "Open Reddit") { item(id, "vote", "Vote on Reddit") }
        }
        val pass = live.actions.pass() ?: return@member app.tell(UNPROVEN)
        run(one) {
            if (attempt != null) return@run check(pass, one, attempt)
            val seen = one.vote
            val from = seen ?: standing(pass, one) ?: return@run item(id, "vote", "Vote on Reddit")
            if (seen == null && from == way) return@run app.tell(if (way > 0) "You already upvoted this" else "You already downvoted this")
            press(pass, one, Change("votePost", from, if (from == way) 0 else way))
        }
    }

    /** Whether the upvote of the post [id] can be pressed from here. */
    fun here(id: String) = live.actions.opens(Actions.UPVOTE, id)

    /** One thing at a time for a post, while other posts go on. It shows at once that something is under way. */
    private fun run(one: Held, act: suspend () -> Unit) {
        one.step = Step.READING
        live.actions.go { try { act() } finally { one.step = null } }
    }

    /** Whether Reddit did not confirm the last vote on the post [id]. That stays, also after a restart, until the reader checks it. */
    fun unsure(id: String) = live.actions.doubt(Actions.target("votePost", id)) != null

    fun check(id: String) = app.member("check your vote") {
        val one = of(id)
        one.step?.let { return@member app.tell(it.said) }
        val attempt = live.actions.doubt(Actions.target("votePost", id)) ?: return@member
        val pass = live.actions.pass() ?: return@member app.tell(UNPROVEN)
        run(one) { check(pass, one, attempt) }
    }

    /**
     * How the post stands for the reader of [pass], as its own page on Reddit says, asked for anew. Null when that page
     * does not plainly show this post to this person, or when their proof ended meanwhile. What another read left behind is
     * never taken for the answer.
     */
    private suspend fun standing(pass: Pass, one: Held): Int? {
        val path = one.path.ifEmpty { return null }
        val answer = live.reader.read("standing", "id" to one.id, "path" to path)
        val seen = answer.head.optJSONObject("standing") ?: return null
        if (!answer.good || !live.actions.holds(pass) || seen.optString("id") != one.id || seen.optString("path") != path || seen.optString("owner") != pass.owner) return null
        val vote = (seen.opt("vote") as? Int)?.takeIf { it in -1..1 } ?: return null
        one.vote = vote
        return vote
    }

    /**
     * Reads how the post stands after the vote [attempt] that Reddit did not confirm. The reader sees it, and that closes
     * this attempt alone, as looked at. It does not say which press made it so. As long as the answer is not plain, the
     * attempt stays. Nothing is pressed again from here.
     */
    private suspend fun check(pass: Pass, one: Held, attempt: String) {
        val target = Actions.target("votePost", one.id)
        val now = standing(pass, one) ?: return app.tell("Couldn’t read your vote on Reddit, so this stays open", "Open Reddit") { item(one.id, "vote", "Vote on Reddit") }
        if (!live.actions.checked(pass, target, attempt)) return app.tell("Couldn’t save that you checked it. Try again in a moment.")
        app.tell("Reddit shows ${when (now) { 1 -> "an upvote"; -1 -> "a downvote"; else -> "no vote" }} from you now. It never confirmed that tap itself.", "Open Reddit") { item(one.id, "vote", "Vote on Reddit") }
    }

    private suspend fun press(pass: Pass, one: Held, change: Change) {
        if (!live.actions.opens(change, one.id)) return item(one.id, "vote", "Vote on Reddit")
        val score = one.score
        fun show(vote: Int?) { one.vote = vote; one.score = if (vote == change.to) score + change.to - change.from else score; one.at = System.currentTimeMillis() }
        one.touched = true
        show(change.to)
        val ended = try { live.actions.press(pass, change, one.id, one.path) { one.step = it } } catch (stopped: CancellationException) {
            show(if (one.step == Step.SENT || unsure(one.id)) null else change.from)
            throw stopped
        }
        when (ended.outcome) {
            Outcome.DONE -> show(change.to)
            Outcome.SAME -> { show(change.to); one.score = score; app.tell(if (change.to > 0) "You already upvoted this" else "This vote was already taken back") }
            Outcome.CHANGED -> { show(change.from); one.vote = ended.now; app.tell("Your vote was different on Reddit. Choose again.") }
            Outcome.HELD -> { show(change.from); app.tell(ended.message, "Open Reddit") { item(one.id, "vote", "Vote on Reddit") } }
            // Reddit's loaded page doesn't show this post, so there is no arrow of it to press.
            Outcome.ABSENT -> { show(change.from); item(one.id, "vote", "Vote on Reddit") }
            Outcome.FAILED -> { show(change.from); app.tell(ended.message.ifEmpty { "Couldn’t vote from here. Nothing was changed." }, "Open Reddit") { item(one.id, "vote", "Vote on Reddit") } }
            // Nobody knows how it stands, so neither arrow is lit. The post says so until the reader checks it.
            Outcome.UNSURE -> { show(null); app.tell("Reddit didn’t confirm your vote", "Check vote") { check(one.id) } }
        }
    }

    /** Opens the post or comment [id] on Reddit, where the reader makes a change themselves. [word] says which, for a guest. */
    fun item(id: String, word: String, title: String) = there(word, of(id).path.ifEmpty { "/comments/${id.removePrefix("t3_")}/" }, title) { reread(id) }
    /** Only Reddit's own answer afterwards can say that something was saved, and only when it was not saved before. */
    fun save(id: String) {
        val one = of(id)
        val before = one.saved.takeIf { one.vote != null }
        there("save this", one.path.ifEmpty { "/comments/${id.removePrefix("t3_")}/" }, if (one.saved) "Remove from saved" else "Save on Reddit") {
            if (!reread(id) || before == null || one.saved == before) return@there
            if (!one.saved) app.tell("Removed from saved")
            else app.tell("Saved", "See saved", Icons.BookmarkFill) { live.account.self?.let { app.open(ProfileScreen(it.name, Part.SAVED)) } }
        }
    }
    fun place(name: String, word: String, title: String) = there(word, "/r/$name/", title) {
        community(name).forget()
        take(live.reader.read("community", "name" to name).rows)
        live.mine.stale()
    }
    fun join(name: String) = place(name, "join r/$name", when (community(name).joined) { true -> "Leave r/$name"; false -> "Join r/$name"; null -> "r/$name" })
    fun newFeed() = there("make a custom feed", "/best/communities/1/", "New custom feed") { live.mine.stale() }
    fun human(name: String, word: String, title: String) = there(word, "/user/$name/", title) {
        person(name).forget()
        take(live.reader.read("person", "name" to name).rows)
    }
    fun there(word: String, path: String, title: String, after: suspend () -> Unit = {}) = app.member(word) { review = after; app.reveal(path, title) }

    /** The reader is back from Reddit. What they went there for is read again, because only Reddit knows what they did. */
    fun returned() { review?.let { after -> review = null; live.scope.launch { after() } } }

    /** Whether Reddit answered about the post [id]. */
    private suspend fun reread(id: String): Boolean {
        val one = of(id)
        if (POST.matches(id)) {
            one.vote = null
            val rows = live.reader.read("post", "id" to id).rows.filter { it.id == id }
            take(rows, sure = true)
            return rows.isNotEmpty()
        }
        // Comments are only read with their thread.
        (app.visits.top as? ThreadScreen)?.reload(live)
        return false
    }

    private companion object {
        val POST = Regex("t3_[a-z0-9]+")
        const val UNPROVEN = "Reddit is still checking who is signed in, so nothing was sent. Try again in a moment."
    }
}
