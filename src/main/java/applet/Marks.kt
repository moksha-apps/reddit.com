package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.*
import org.json.JSONObject

/** What can change about a post or a comment while it is on screen. Every place that shows it reads the same one. */
@Stable
class Held(val id: String) {
    var vote by mutableIntStateOf(0)
    var score by mutableLongStateOf(0)
    var saved by mutableStateOf(false)
    var followed by mutableStateOf(false)
    /** The writer hears about replies to it. */
    var replies by mutableStateOf(false)
    var hidden by mutableStateOf(false)
    internal var hideChanged = false
    /** Reddit confirmed that it was hidden from here, so this can be undone. Otherwise it can only be shown again. */
    var hideDone by mutableStateOf(false)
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
    /** The flair the reader gave it here, "" for none, or null when nothing changed. */
    var flair by mutableStateOf<String?>(null)
    /** Its poll as Reddit shows it after the reader voted here. */
    var poll by mutableStateOf<Poll?>(null)
    var voting by mutableStateOf(false)
    /** The reader deleted it here. */
    var gone by mutableStateOf(false)
    /** New words the reader gave it here, until the thread is read again. */
    var edited by mutableStateOf<String?>(null)
    /** The reader changed the vote here, so its number rolls. */
    var touched by mutableStateOf(false)
    var waiting by mutableIntStateOf(0)
    internal var at = 0L
    /** Its address on Reddit, for what only Reddit's own page can do. */
    internal var path = ""
}

/** What the reader has with a community or a person. */
@Stable
class Tie(val name: String) {
    var joined by mutableStateOf(false)
    var favorite by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var level by mutableStateOf("")
    var blocked by mutableStateOf(false)
    var waiting by mutableIntStateOf(0)
    internal var at = 0L
}

/**
 * What is known about one community or person in one custom feed. Only Reddit's word makes it [IN] or [OUT]. A change
 * is [PENDING] until Reddit answers, and what Reddit does not say is [UNKNOWN] and never shown as either.
 */
enum class Filed { CHECKING, PENDING, IN, OUT, UNKNOWN }
internal val COMMUNITY_ID = Regex("t5_[a-z0-9]+")

/** The state of everything shown, and every switch that changes it. */
class Marks(private val app: App, private val live: Live) {
    private val held = HashMap<String, Held>()
    private val ties = HashMap<String, Tie>()

    fun of(id: String) = held.getOrPut(id) { Held(id) }
    fun community(name: String) = ties.getOrPut("r/${name.lowercase()}") { Tie(name) }
    fun person(name: String) = ties.getOrPut("u/${name.lowercase()}") { Tie(name) }
    fun clear() { held.clear(); ties.clear(); filed.clear(); sworn.clear(); looked.clear() }

    /** Takes over what Reddit says now, but not over what the reader changed a moment ago. */
    fun take(rows: List<applet.Row>, hiddenPosts: Boolean = false) {
        val now = System.currentTimeMillis()
        fun fresh(one: Held) = one.waiting == 0 && now - one.at > 30_000
        fun fresh(one: Tie) = one.waiting == 0 && now - one.at > 30_000
        for (row in rows) when (row) {
            is Post -> of(row.id).let {
                it.path = row.path
                // Only the owner's Hidden list establishes membership. Post.hidden refers to the score.
                if (hiddenPosts && (!it.hideChanged || fresh(it))) it.hidden = true
                it.warned(row.nsfw, row.spoiler, fresh(it))
                row.cross?.let { first -> of(first.id).let { one -> one.warned(first.nsfw, first.spoiler, fresh(one)) } }
                if (fresh(it)) { it.vote = row.vote; it.score = row.score; it.saved = row.saved; it.followed = row.followed; it.replies = row.replies; it.flair = null; it.touched = false }
            }
            is Remark -> of(row.id).let { it.path = row.path; if (fresh(it)) { it.vote = row.vote; it.score = row.score; it.saved = row.saved; it.followed = row.followed; it.replies = row.replies; it.touched = false; it.edited = null } }
            is Said -> of(row.id).let { it.path = row.path; if (fresh(it)) { it.vote = row.vote; it.score = row.score } }
            // Search does not say how the reader voted, and shows warnings only as icons, so what is already known stays.
            is Found -> of(row.id).let { it.path = row.path; it.warned(row.nsfw, row.spoiler, fresh(it)); if (fresh(it)) it.score = row.score }
            is About -> community(row.name).let { if (fresh(it)) { it.joined = row.joined; it.favorite = row.favorite; it.muted = row.muted; it.level = row.level } }
            // A list that does not say whether the reader is a member changes nothing here. The switch itself asks Reddit first.
            is Community -> community(row.name).let { if (fresh(it) && row.joined != null) { it.joined = row.joined; it.favorite = row.favorite } }
            is Profile -> person(row.name).let { if (fresh(it)) { it.joined = row.followed; it.blocked = row.blocked } }
            else -> Unit
        }
    }

    /** How often each post was asked for. */
    private val looked = HashMap<String, Int>()
    private val looks = Semaphore(2)
    /**
     * Asks Reddit for the warnings of a post that is on screen and came without them. Two are asked for at a time and [LOOKS] in
     * all, and one that did not load is tried [TRIES] times. One that began goes on after its row scrolled away. A post
     * without an answer stays covered until the reader shows or opens it.
     */
    suspend fun look(id: String) {
        fun open() = POST.matches(id) && !of(id).known && (looked[id] ?: 0) < TRIES && (id in looked || looked.size < LOOKS)
        while (open()) {
            looks.withPermit {
                if (open()) live.scope.launch {
                    looked[id] = (looked[id] ?: 0) + 1
                    val answer = live.reader.read("post", "id" to id)
                    take(answer.rows.filter { it.id == id })
                    if (answer.good) looked[id] = TRIES
                }.join()
            }
            if (open()) delay(AGAIN)
        }
    }

    private fun ask(kind: String, id: String, value: Any, vararg more: Pair<String, Any>) =
        JSONObject().put("kind", kind).put("id", id).put("value", value).apply { more.forEach { (name, one) -> put(name, one) } }

    private fun <T : Any> post(one: Held, kind: String, from: T, to: T, word: String, sub: String = "", done: (Outcome) -> Unit = {}, show: (T) -> Unit): Unit = app.member(word) {
        live.actions.wish("$kind ${one.id}", from, to, { one.waiting += if (it) 1 else -1; one.at = System.currentTimeMillis() }, show,
            { live.actions.turn(ask(kind, one.id, it, "sub" to sub)) }, done) { ended, last -> settle(ended, word, one.path, { post(one, kind, last, to, word, sub, done, show) }) { show(last) } }
    }

    /**
     * Puts back what was shown. Only a write Reddit surely refused is offered again. When it was not certain that a
     * control belongs to this very thing, it was not pressed, and Reddit's own page at [path] is offered instead.
     */
    private fun settle(ended: Ended, word: String, path: String = "", again: (() -> Unit)? = null, back: () -> Unit) {
        if (ended.message == Actions.UNREAD && path.isNotEmpty()) {
            back()
            app.tell("Couldn’t $word from here. Nothing was changed.", "Open on Reddit") { app.reveal(path, "Reddit") }
        }
        else if (ended.outcome == Outcome.FAILED) {
            back()
            val text = ended.message.ifEmpty { if (word == "vote") "Reddit didn’t take that vote. Put back as it was." else "Couldn’t $word. Nothing was changed." }
            if (again == null) app.tell(text) else app.tell(text, "Try again", run = again)
        }
        else app.tell("Not confirmed by Reddit")
    }

    /** [way] is 1 for up and -1 for down. The same arrow again takes the vote back. */
    fun vote(id: String, sub: String, way: Int) {
        val one = of(id)
        val to = if (one.vote == way) 0 else way
        post(one, if (id.startsWith("t3_")) "votePost" else "voteComment", one.vote, to, "vote", sub) { one.touched = true; one.score += it - one.vote; one.vote = it }
    }

    fun save(id: String, sub: String) {
        val one = of(id)
        val to = !one.saved
        post(one, if (id.startsWith("t3_")) "savePost" else "saveComment", one.saved, to, if (to) "save this" else "remove this", sub, { if (it == Outcome.DONE) if (to) app.tell("Saved", "See saved") { live.account.self?.let { app.open(ProfileScreen(it.name, Part.SAVED)) } }
            else app.tell("Removed from saved", "Undo") { if (!one.saved) save(id, sub) }
            else if (it == Outcome.SAME) app.tell(if (to) "This was saved before" else "This wasn’t saved any more")
            else if (it == Outcome.SEEN) app.tell(if (to) "This is saved" else "This isn’t saved") }) { one.saved = it }
    }

    fun follow(id: String, sub: String) {
        val one = of(id)
        val to = !one.followed
        post(one, if (id.startsWith("t3_")) "followPost" else "followComment", one.followed, to, "follow this", sub, { if (it.stands) app.tell(if (to) "You’ll hear about new replies" else "No longer followed") }) { one.followed = it }
    }

    fun hide(id: String, to: Boolean) {
        val one = of(id)
        post(one, "hidePost", one.hidden, to, if (to) "hide this post" else "show this post again", done = { one.hideDone = to && it == Outcome.DONE }) {
            one.hideChanged = true
            one.hidden = it
        }
    }
    /** Asks Reddit to suggest less from this community. It keeps no state that could be shown. */
    fun fewer(post: Post) = app.member("change your suggestions") {
        live.actions.wish("fewerPost ${post.id}", false, true, {}, {}, { live.actions.turn(ask("fewerPost", post.id, it, "sub" to post.subId, "source" to post.suggested)) },
            { if (it.stands) app.tell("Reddit was asked to show fewer posts like this") }) { ended, _ -> settle(ended, "change your suggestions", post.path) {} }
    }
    fun adult(id: String) = of(id).let { one -> warn(one, "adultPost", one.nsfw) { one.nsfw = it } }
    fun spoiler(id: String) = of(id).let { one -> warn(one, "spoilerPost", one.spoiler) { one.spoiler = it } }

    /** Puts a warning on a post at once, but takes one off only when Reddit confirmed it, so the cover stays until then. */
    private fun warn(one: Held, kind: String, now: Boolean?, set: (Boolean?) -> Unit) {
        val to = now != true
        post(one, kind, !to, to, "change this post", done = { if (it.stands) set(to) }) { if (it) set(true) else if (to) set(now) }
    }

    fun replies(id: String, sub: String, aloud: Boolean = true) {
        val one = of(id)
        val to = !one.replies
        post(one, if (id.startsWith("t3_")) "repliesPost" else "repliesComment", one.replies, to, "change this", sub, { if (it.stands && aloud) app.tell(if (to) "Reply notifications are on" else "Reply notifications are off") }) { one.replies = it }
    }

    /** Marks everything that happened as read. */
    fun readAll(done: suspend () -> Unit) = app.member("mark these as read") {
        live.actions.wish("readAll", false, true, {}, {}, { live.actions.turn(ask("readAll", "all", it)) }, { if (it.stands) live.scope.launch { done() } }) { ended, _ -> settle(ended, "mark these as read") {} }
    }

    private fun <T : Any> tie(tie: Tie, kind: String, id: String, from: T, to: T, word: String, done: (Outcome) -> Unit = {}, show: (T) -> Unit) = app.member(word) {
        live.actions.wish("$kind ${tie.name}", from, to, { tie.waiting += if (it) 1 else -1; tie.at = System.currentTimeMillis() }, show,
            { live.actions.turn(ask(kind, id, it, "name" to tie.name)) }, done) { ended, last -> settle(ended, word, if (kind == "follow" || kind == "block") "/user/${tie.name}/" else "/r/${tie.name}/") { show(last) } }
    }

    fun join(name: String, id: String) {
        val tie = community(name)
        val to = !tie.joined
        val favorite = tie.favorite
        tie(tie, "join", id, tie.joined, to, if (to) "join r/$name" else "leave r/$name", {
            if (it.stands) live.mine.stale()
            if (it == Outcome.DONE) app.tell(if (to) "Joined r/$name" else "Left r/$name", "Undo") { if (tie.joined == to) join(name, id) }
            else if (it.stands) app.tell(if (to) "You’re already in r/$name" else "You’re not in r/$name")
        }) { tie.joined = it; tie.favorite = it && favorite }
    }
    fun favorite(name: String, id: String) {
        val tie = community(name)
        val to = !tie.favorite
        tie(tie, "favorite", id, tie.favorite, to, "change favorites", {
            if (it.stands) live.mine.stale()
            if (it == Outcome.DONE && to) app.tell("r/$name moves to the top of your list", "Undo") { if (tie.favorite) favorite(name, id) }
            else if (it.stands && to) app.tell("r/$name is at the top of your list")
        }) { tie.favorite = it }
    }
    fun mute(name: String, id: String) {
        val tie = community(name)
        val to = !tie.muted
        tie(tie, "mute", id, tie.muted, to, if (to) "mute r/$name" else "unmute r/$name", {
            if (it == Outcome.DONE) app.tell(if (to) "r/$name won’t show in your feeds" else "r/$name can show in your feeds again", "Undo") { if (tie.muted == to) mute(name, id) }
            else if (it.stands) app.tell(if (to) "r/$name is already muted" else "r/$name isn’t muted")
        }) { tie.muted = it }
    }
    fun level(name: String, id: String, to: String) { val tie = community(name); tie(tie, "level", id, tie.level, to, "change notifications") { tie.level = it } }
    fun friend(name: String, id: String) {
        val tie = person(name)
        val to = !tie.joined
        tie(tie, "follow", id, tie.joined, to, "follow u/$name", {
            if (it == Outcome.DONE) app.tell(if (to) "Following u/$name" else "Not following u/$name any more", "Undo") { if (tie.joined == to) friend(name, id) }
            else if (it.stands) app.tell(if (to) "You already follow u/$name" else "You don’t follow u/$name")
        }) { tie.joined = it }
    }
    fun block(name: String, id: String) {
        val tie = person(name)
        val to = !tie.blocked
        fun go() = tie(tie, "block", id, tie.blocked, to, if (to) "block u/$name" else "unblock u/$name", { if (it.stands) app.tell(if (to) "u/$name is blocked" else "u/$name is no longer blocked") }) { tie.blocked = it }
        if (to) app.ask("Block u/$name?", "They can’t message you, and you won’t see each other’s posts and comments.", "Block", danger = true) { go() } else go()
    }

    private val filed = mutableStateMapOf<String, Filed>()
    /** When Reddit's reply to a change made here proved it. Its list of feeds can be a minute behind that. */
    private val sworn = HashMap<String, Long>()
    private val asks = Semaphore(2)
    private fun place(path: String, id: String) = "$path $id"
    /** Whether the community or person [id] is in the custom feed at [path], or null while nobody asked. */
    fun filed(path: String, id: String): Filed? = filed[place(path, id)]

    /** Takes over what Reddit's list of feeds says about [id]. It never marks a person, so without a mark nothing is known. */
    fun heard(id: String, feeds: List<Custom>) {
        for (one in feeds) {
            val key = place(one.path, id)
            if (filed[key] == Filed.PENDING || System.currentTimeMillis() - (sworn[key] ?: 0L) < 60_000) continue
            filed[key] = if (one.added) Filed.IN else if (id.matches(COMMUNITY_ID)) Filed.OUT else Filed.UNKNOWN
        }
    }

    /** Asks Reddit about one row while it is on screen. Two are asked for at a time, and the rest wait for their turn. */
    suspend fun check(path: String, id: String, again: Boolean = false) {
        val key = place(path, id)
        if (filed[key] != null && !(again && filed[key] == Filed.UNKNOWN)) return
        filed[key] = Filed.CHECKING
        try {
            val answer = asks.withPermit { live.reader.read("folders", "id" to id) }
            heard(id, answer.rows.filterIsInstance<Custom>())
            if (filed[key] == Filed.CHECKING) filed[key] = Filed.UNKNOWN
        } finally { if (filed[key] == Filed.CHECKING) filed.remove(key) }
    }

    /** Puts the community or person [id] into a custom feed or takes it out. The row shows the change once Reddit confirmed it. */
    fun folder(path: String, name: String, id: String, to: Boolean) {
        val key = place(path, id)
        val before = filed[key]
        if (before == Filed.PENDING) return
        live.actions.wish("folder $key", !to, to, {}, { filed[key] = Filed.PENDING }, { live.actions.turn(ask("folder", id, it, "at" to path)) },
            { if (it.stands) { filed[key] = if (to) Filed.IN else Filed.OUT; sworn[key] = System.currentTimeMillis() } }) { ended, _ ->
            // Reddit marks no person in its list of feeds, and it can miss a community for a minute. Its own page has the whole list.
            val unread = ended.message == Actions.UNREAD
            filed[key] = if (unread || ended.outcome != Outcome.FAILED) Filed.UNKNOWN else before ?: Filed.UNKNOWN
            if (unread) app.tell("Reddit doesn’t show whether this is in $name", "Open on Reddit") { app.reveal(path, name) }
            else settle(ended, "change $name", path) {}
        }
    }

    suspend fun makeFolder(name: String, secret: Boolean, with: String): Ended =
        live.actions.press("send", ask("makeFolder", "new", secret, "with" to with), name).also {
            val owner = live.account.self?.name
            if (it.outcome == Outcome.DONE && owner != null && copyDestination(it.result, "", owner) != null)
                live.mine.add(Custom(it.result, name, it.result, "", 0, false))
            if (it.outcome != Outcome.FAILED) live.mine.stale()
        }

    fun deleteFolder(path: String) = app.member("delete this") {
        live.actions.go {
            val ended = live.actions.press("send", JSONObject().put("kind", "deleteFolder").put("id", path))
            if (ended.outcome == Outcome.DONE) { app.tell("Deleted"); live.mine.remove(path); live.mine.stale(); if (app.visits.top.key == "custom:$path") app.leave() }
            else settle(ended, "delete this", path) {}
        }
    }

    /** Votes in a poll. Reddit takes one vote per person and never changes it, so what stands there is always read again. */
    fun ballot(post: Post, poll: Poll, option: Option) = app.member("vote") {
        val one = of(post.id)
        if (one.voting) return@member
        one.voting = true
        live.actions.go {
            try {
                val ended = live.actions.turn(ask("votePoll", post.id, option.id))
                val now = (live.reader.read("post", "id" to post.id).rows.firstOrNull { it.id == post.id } as? Post)?.poll?.takeIf { it.options.none { left -> left.id.isNotEmpty() } }
                if (now != null) one.poll = now
                // The counts stay unknown until Reddit tells them.
                else if (ended.outcome == Outcome.DONE) one.poll = poll.copy(options = poll.options.map { it.copy(id = "", chosen = it.id == option.id, votes = -1) })
                if (ended.outcome == Outcome.DONE || ended.outcome == Outcome.SEEN && now != null) return@go
                if (now != null) app.tell("You already voted here, or the poll is over") else settle(ended, "vote", post.path) {}
            } finally { one.voting = false }
        }
    }

    /** Gives a post another flair, or none, on the page of that post. */
    fun flair(post: Post, flair: Flair?) = app.member("change the flair") {
        val one = of(post.id)
        val before = one.flair
        val next = flair?.text.orEmpty()
        if (one.waiting > 0 || next == (before ?: post.flair)) return@member
        one.flair = next
        live.actions.go {
            one.waiting++
            val ended = if (live.desk.open(post.path)) live.actions.press("post", JSONObject().put("kind", "flair").put("id", post.id).put("value", flair?.id.orEmpty())) else Ended(Outcome.FAILED)
            live.desk.left()
            one.waiting--
            one.at = System.currentTimeMillis()
            if (!ended.outcome.stands) settle(ended, "change the flair", post.path) { one.flair = before }
        }
    }

    fun delete(id: String, sub: String) = app.member("delete this") {
        val one = of(id)
        live.actions.go {
            one.waiting++
            val ended = live.actions.press("send", JSONObject().put("kind", if (id.startsWith("t3_")) "deletePost" else "deleteComment").put("id", id).put("sub", sub))
            one.waiting--
            if (ended.outcome == Outcome.DONE) {
                one.gone = true
                // A deleted post has no page left to stand on, so the reader ends among their other posts.
                if ((app.visits.top as? ThreadScreen)?.id == id) { app.leave(); app.choose(Tab.ME) }
                app.tell(if (id.startsWith("t3_")) "Post deleted" else "Comment deleted")
            }
            else settle(ended, "delete this", one.path) {}
        }
    }

    private companion object {
        const val LOOKS = 100
        const val TRIES = 2
        const val AGAIN = 5_000L
        val POST = Regex("t3_[a-z0-9]+")
    }
}
