package applet

import android.content.Context
import android.util.Log
import androidx.compose.runtime.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Keeps copies of a few feeds on this phone, to read without a connection. Each belongs to the account that was proven when
 * it was made, or to the reader without one, and only they see it. It holds only posts that Reddit shows to anybody: every
 * one is read again without the sign-in, and what Reddit then limits or doesn't answer is left out.
 *
 * A copy is made beside the older one and takes its place in one step at the end. Whatever cuts it short, the older one stays.
 */
@Stable
class Offline(private val app: App, private val live: Live) {
    /**
     * What is kept of one feed: how many [posts] and from when, how many more did not come through, how many pictures are
     * [missing], and the bytes of its [words] and [pictures]. Without posts the copy can't be read.
     */
    class Copy(val at: Long, val posts: Int, val left: Int, val missing: Int, val words: Long, val pictures: Long)
    /** A copy that is being made. */
    class Run(val feed: Feed) {
        var done by mutableIntStateOf(0)
        var of by mutableIntStateOf(0)
        internal var job: Job? = null
        private val tally = sortedMapOf<String, Int>()
        /** Counts one post by what was decided about it. Only words from this list are ever written down. */
        internal fun count(what: String, why: String = "") {
            val word = listOfNotNull(what, why.takeIf { it.isNotEmpty() }?.let { if (it in REASONS) it else "other" }).joinToString(" ")
            tally[word] = (tally[word] ?: 0) + 1
        }
        /** Says how many posts were kept and how many were left out for each reason. It names no post, person or community. */
        internal fun report() { if (tally.isNotEmpty()) Log.i("Moksha", "Posts for offline reading: " + tally.entries.joinToString { "${it.key} ${it.value}" }) }
    }
    /** How the last one ended. */
    class End(val text: String, val good: Boolean = false)
    /** The posts of one copy and when they were read. */
    class Read(val at: Long, val posts: List<KeptPost>)

    var run by mutableStateOf<Run?>(null)
        private set
    val ends = mutableStateMapOf<Feed, End>()
    /** What is kept for this reader, or null while that is being looked up. */
    var copies by mutableStateOf<Map<Feed, Copy>?>(null)
        private set
    private var clearing by mutableStateOf(false)
    /** Nothing is being kept or cleared, and what is shown of the files is up to date. */
    val idle get() = run == null && !clearing

    private val account get() = live.account
    /** Whose copies these are. Nobody's while it isn't proven who is here. */
    private val owner get() = if (account.covered) null else when (account.phase) {
        Phase.READY -> account.ownerScope
        Phase.GUEST -> "guest"
        else -> null
    }
    private val slot = app.profiles.current
    private fun home(owner: String) = File(File(root(app.context), slot), ownerKey(owner))

    /** Ends a copy that is being made. What it wrote is deleted. */
    fun stop() { run?.job?.cancel() }

    /** Somebody else may come next. */
    fun forget() {
        stop()
        ends.clear()
        copies = null
    }

    /** Looks up what is kept, and tidies what a copy left that was cut short, such as when the phone closed the applet. */
    suspend fun look() {
        val mine = owner ?: return
        val found = lane.withLock { withContext(Dispatchers.IO) {
            Feed.entries.mapNotNull { feed ->
                val place = Place(home(mine), feed)
                if (run?.feed != feed) place.tidy()
                if (place.whole.exists()) feed to copy(place, mine) else null
            }.toMap()
        } }
        if (owner == mine) copies = found
    }

    private fun copy(place: Place, mine: String): Copy {
        val shots = place.shots()
        val text = place.text.length()
        val said = said(place, mine) ?: return Copy(0, 0, 0, 0, text, shots.sumOf { it.length() })
        return Copy(said.getLong("at"), said.getJSONArray("rows").length(), said.optInt("left"), (said.optInt("pictures") - shots.size).coerceAtLeast(0), text, shots.sumOf { it.length() })
    }

    /** What a copy says of itself, or null when it is not whole or not of [mine]. */
    private fun said(place: Place, mine: String): JSONObject? = try {
        JSONObject(place.text.readText()).takeIf { it.optInt("version") == VERSION && it.optString("owner") == ownerKey(mine) && it.optString("feed") == place.feed.name && it.optLong("at") > 0 && it.optJSONArray("rows") != null }
    } catch (_: IOException) { null } catch (_: org.json.JSONException) { null }

    /** The kept posts of [feed] for whoever is proven to be here, or null. */
    suspend fun open(feed: Feed): Read? {
        val mine = owner ?: return null
        val read = lane.withLock { withContext(Dispatchers.IO) {
            val place = Place(home(mine), feed)
            if (run?.feed != feed) place.tidy()
            said(place, mine)?.let { said ->
                val at = said.getLong("at")
                Read(at, said.getJSONArray("rows").each { (row(it) as? Post)?.takeIf(::plain)?.let { KeptPost(it, at, feed) } })
            }
        } }
        return read?.takeIf { owner == mine && it.posts.isNotEmpty() }
    }

    /** A picture that was kept with [feed]. */
    suspend fun picture(feed: Feed, url: String): ByteArray? {
        val mine = owner ?: return null
        return withContext(Dispatchers.IO) {
            try { File(Place(home(mine), feed).whole, ownerKey(url)).takeIf { it.isFile }?.readBytes() } catch (_: IOException) { null }
        }.takeIf { owner == mine }
    }

    /** Makes a new copy of [feed]. One is made at a time, only on a connection without a data limit, and only while the reader stays. */
    fun keep(feed: Feed) {
        if (!idle) return
        val mine = owner ?: return
        if (!app.appearance.online) { ends[feed] = End("You’re offline."); return }
        val stops = app.stops
        fun here() = app.live === live && app.front && app.stops == stops && owner == mine
        val now = Run(feed)
        run = now
        ends -= feed
        val place = Place(home(mine), feed)
        // It begins at once, so it also tidies up after a stop that follows in the same moment.
        now.job = live.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var end: End? = null
            try {
                val wanted = { here() && !app.appearance.metered && app.appearance.online }
                val made = coroutineScope {
                    // A request that is under way ends with the connection it was allowed on.
                    val watch = launch { snapshotFlow(wanted).first { !it }; throw Gone() }
                    make(now, place, mine, wanted).also { watch.cancel() }
                }
                end = made.end
                if (made.words != null) withContext(NonCancellable) {
                    lane.withLock { write { place.store(made.words) { if (now.job?.isActive == false) throw CancellationException(); if (!wanted()) throw Gone() } } }
                }
            } catch (_: Full) {
                end = End("This phone couldn’t store it. Free some space, then try again.")
            } catch (_: Gone) {
                end = if (here()) End("Your Wi-Fi connection ended.") else null
            } catch (stopped: CancellationException) {
                end = null
                throw stopped
            } finally {
                now.report()
                withContext(NonCancellable) {
                    lane.withLock { withContext(Dispatchers.IO) { place.fresh.deleteRecursively() } }
                    // Whoever is here now may be somebody else.
                    if (owner == mine || app.live === live && account.ownerScope == mine) ends[feed] =
                        end ?: End(if (here()) "The download was stopped." else "The download ended, because Reddit left the screen or your account had to be checked again.")
                    look()
                    if (run === now) run = null
                }
            }
        }
    }

    private class Full : IOException()
    private class Gone : IOException()

    /** What came of a run: how it ends, and the [words] to store with the new pictures if there are any. */
    private class Made(val end: End, val words: String? = null)

    private suspend fun make(now: Run, place: Place, mine: String, wanted: () -> Boolean): Made {
        fun check() { if (!wanted()) throw Gone() }
        val ids = LinkedHashSet<String>()
        val guest = account.phase == Phase.GUEST
        val popular = guest && place.feed == Feed.POPULAR
        var at = if (popular) Site.POPULAR else place.feed.at + if (place.feed == Feed.POPULAR) Sort.BEST.name else ""
        // Whether the list came to its own end, or gave as many posts as are kept.
        var whole = false
        for (part in 0 until PARTS) {
            check()
            val answer = live.reader.read(if (popular) "popular" else "posts", "at" to at, wanted = wanted)
            check()
            if (!answer.good) return Made(End(why(answer)))
            val posts = answer.rows.filterIsInstance<Post>().filter { it.id.isNotEmpty() }
            for (post in posts) if (!post.promoted) ids += post.id
            at = answer.next
            // The last part of a list has posts and names no next one. One with neither was not understood, and says nothing about the end.
            whole = ids.size >= POSTS || at.isEmpty() && posts.isNotEmpty()
            if (at.isEmpty() || ids.size >= POSTS) break
        }
        if (ids.isEmpty()) return Made(End("Reddit listed no posts."))
        if (!whole && older(place, mine) != null) return Made(End("The list of posts came incomplete. Your older copy stays."))
        // More are listed than are kept, so a post that is left out makes room for the next one.
        val some = ids.take(TRIES)
        now.of = minOf(POSTS, some.size)
        lane.withLock { write { place.fresh.deleteRecursively(); if (!place.fresh.mkdirs()) throw IOException(); place.room(0) } }
        val rows = JSONArray()
        val names = HashSet<String>()
        var closed = 0; var left = 0; var shots = 0; var got = 0; var spared = 0; var misses = 0; var spent = false
        val budget = Images.Budget(SPACE)
        for ((count, id) in some.withIndex()) {
            if (rows.length() == POSTS) break
            check()
            val answer = live.reader.read("kept", "id" to id, wanted = wanted)
            check()
            val text = (answer.rows.firstOrNull() as? Copied)?.text
            when {
                text != null -> {
                    misses = 0
                    // The page stays free for the reader while a post is taken apart.
                    val (json, wants) = withContext(Dispatchers.Default) { JSONObject(text).let { it to (row(it) as? Post)?.takeIf(::plain)?.let(::pictures)?.map { url -> url to ownerKey(url) } } }
                    if (wants == null) { now.count("left", "card"); closed++ } else {
                        now.count("kept")
                        rows.put(json)
                        for ((url, name) in wants) {
                            if (!names.add(name)) continue
                            shots++
                            // Once a picture finds too little left of what all of them may take, no other is asked for.
                            if (spent) { spared++; continue }
                            check()
                            val shot = app.images.fetch(url, SHOT, budget, wanted)
                            check()
                            when {
                                shot.bytes != null -> { write { place.room(shot.bytes.size); File(place.fresh, name).writeBytes(shot.bytes) }; got++ }
                                shot.end == Images.End.LARGE -> spared++
                                shot.end == Images.End.SPENT -> { spared++; spent = true }
                                shot.end == Images.End.SLOW -> return Made(End(SLOW))
                            }
                        }
                    }
                }
                answer.code == 429 -> return Made(End(SLOW))
                // Reddit showed it with a limit, or as removed or taken from another post.
                answer.status == "barred" -> { now.count("left", answer.head.optString("why", "other")); misses = 0; closed++ }
                // Everything else proves nothing about the post. Only no answer at all speaks against the connection.
                else -> { if (answer.status == "unclear") now.count("unclear", answer.head.optString("why", "other")) else now.count("unanswered"); left++; if (answer.good || answer.status == "unclear" || answer.code in 400..499) misses = 0 else misses++ }
            }
            now.done = rows.length()
            if (misses == MISSES) { left += (now.of - rows.length() - left).coerceIn(0, some.size - count - 1); break }
        }
        val kept = rows.length()
        val failed = shots - got - spared
        // With all the places filled, nothing is missing for a post that couldn't be checked.
        val short = if (kept == POSTS) 0 else left
        val notes = listOfNotNull(
            if (!whole) "The list of posts came incomplete." else null,
            if (left > 0) "${counted(left.toLong(), "post")} couldn’t be checked." else null,
            if (closed > 0) "${counted(closed.toLong(), "post")} left out: limited, removed, an ad or shared from another post." else null,
            if (spared > 0) "${counted(spared.toLong(), "picture")} left out, because of ${if (spared == 1) "its" else "their"} size." else null,
            if (failed > 0) "${counted(failed.toLong(), "picture")} didn’t load." else null)
        if (kept == 0) return Made(End((listOf("No post was kept.") + notes).joinToString(" ")))
        // A copy with more posts stays, whatever the reason that fewer came now. One with more pictures stays when some of the new ones failed.
        older(place, mine)?.let { (posts, pictures) ->
            if (kept < posts || (left > 0 || failed > 0) && got < pictures) return Made(End((listOf("Your older copy stays, because it holds more.") + notes).joinToString(" ")))
        }
        val words = withContext(Dispatchers.Default) { JSONObject().put("version", VERSION).put("owner", ownerKey(mine)).put("feed", place.feed.name).put("at", System.currentTimeMillis())
            .put("left", short).put("pictures", shots).put("rows", rows).toString() }
        return Made(End((listOf("${counted(kept.toLong(), "post")} kept.") + notes).joinToString(" "), whole && short == 0 && failed == 0), words)
    }

    /** How many posts and pictures the present copy holds, or null without one that can be read. */
    private suspend fun older(place: Place, mine: String): Pair<Int, Int>? = lane.withLock { withContext(Dispatchers.IO) {
        said(place, mine)?.getJSONArray("rows")?.length()?.takeIf { it > 0 }?.let { it to place.shots().size }
    } }

    /** A phone without room says so in different ways, so every failure to write counts as that. */
    private suspend fun write(work: () -> Unit) = withContext(Dispatchers.IO) {
        try { work() } catch (gone: Gone) { throw gone } catch (_: IOException) { throw Full() }
    }

    private fun why(answer: Answer) = when {
        answer.status == "offline" -> "You’re offline."
        answer.code == 429 -> SLOW
        else -> "Reddit didn’t answer."
    }

    /** Deletes the copy of [feed], or all of them. Posts that are on the screen stay there until the list loads again. Null when nothing was tried. */
    suspend fun clear(feed: Feed? = null): Boolean? = change { mine ->
        if (feed == null) !home(mine).exists() || home(mine).deleteRecursively()
        else Place(home(mine), feed).run { listOf(fresh, old, whole).all { !it.exists() || it.deleteRecursively() } }
    }?.also { if (it) { if (feed == null) ends.clear() else ends -= feed } }

    /** Deletes the pictures of all copies. The posts stay. Null when nothing was tried. */
    suspend fun clearPictures(): Boolean? = change { mine -> Feed.entries.flatMap { Place(home(mine), it).shots() }.map { it.delete() }.all { it } }

    /** Does what the reader asked of their files. Whose they are is settled first, and nothing else starts until the screen shows the outcome. */
    private suspend fun change(work: (String) -> Boolean): Boolean? {
        val mine = owner?.takeIf { idle } ?: return null
        clearing = true
        try {
            return withContext(NonCancellable) {
                lane.withLock { withContext(Dispatchers.IO) { work(mine) } }.also { look() }
            }
        } finally { clearing = false }
    }

    /** The files of one feed. */
    private class Place(home: File, val feed: Feed) {
        val whole = File(home, feed.name)
        val fresh = File(home, "${feed.name}.new")
        val old = File(home, "${feed.name}.old")
        val text = File(whole, TEXT)
        fun shots() = whole.listFiles().orEmpty().filter { it.isFile && it.name != TEXT }

        /** Leaves the phone some free space beyond the [size] that is written next. */
        fun room(size: Int) { if (fresh.usableSpace - size < ROOM) throw Full() }

        /** Puts the new copy in the place of the older one. */
        fun store(words: String, last: () -> Unit) {
            val bytes = words.toByteArray()
            room(bytes.size)
            File(fresh, TEXT).outputStream().use { it.write(bytes); it.fd.sync() }
            last()
            old.deleteRecursively()
            if (whole.exists() && !whole.renameTo(old)) throw IOException()
            if (!fresh.renameTo(whole)) { old.renameTo(whole); throw IOException() }
            old.deleteRecursively()
        }

        /** After an exchange that was cut short, the older copy goes back when the new one is not in its place. */
        fun tidy() {
            fresh.deleteRecursively()
            if (whole.exists()) old.deleteRecursively() else old.renameTo(whole)
        }
    }

    companion object {
        const val POSTS = 20
        /** So many posts are looked at to keep that many. */
        private const val TRIES = 30
        private const val SLOW = "Reddit asks you to slow down. Try again later."
        private const val VERSION = 1
        /** Files change hands one at a time, also when the session starts anew. */
        private val lane = Mutex()
        private const val TEXT = "posts.json"
        /** A feed's first parts are only a few posts each. */
        private const val PARTS = 8
        /** So many posts in a row without an answer mean that the connection is gone. */
        private const val MISSES = 3
        /** The words that the page gives for leaving a post out, and "card" for one that the check here refuses. */
        private val REASONS = setOf("gate", "part", "shape", "ad", "crosspost", "second", "community", "adult", "limited", "removed", "conflict", "mark", "state", "long", "card")
        /** The most that is read from the network for the pictures of one feed, with every failed try, and the largest picture. */
        const val SPACE = 8_000_000L
        private const val SHOT = 2 shl 20
        /** What has to stay free on the phone. */
        private const val ROOM = 64L shl 20
        private fun root(context: Context) = File(context.noBackupFilesDir, "offline")
        /** Deletes everything kept in a browser profile. */
        fun erase(context: Context, slot: String) = File(root(context), slot).run { !exists() || deleteRecursively() }

        /** Nothing about [post] limits who may see it. What isn't known counts as a limit. */
        private fun plain(post: Post) = post.nsfw == false && post.spoiler != null && !post.gone && post.removed.isEmpty() && !post.promoted && post.cross == null && post.type != "crosspost"

        /** The pictures that the card of [post] shows. A film keeps only its picture. */
        private fun pictures(post: Post): List<String> = (listOf(post.icon) + shots(post.media).map { it.url }).filter { it.isNotEmpty() && Images.ours(it) }.distinct()
        /** Those of [media] that are kept. */
        fun shots(media: Media?): List<Still> = when (media) {
            is Stills -> media.items.take(3)
            is Preview -> media.items.take(1)
            is Video -> if (media.poster.isEmpty()) emptyList() else listOf(Still(media.poster, "", "", 0, 0))
            null -> emptyList()
        }
    }
}
