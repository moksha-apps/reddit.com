package applet

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal const val PHONE_POSTS = "phonePosts"
internal const val PHONE_LIMIT = 100
private val communityName = Regex("[a-zA-Z0-9_-]{1,40}")

/** A separate preferences file per browser profile, and a separate key space per verified owner. */
class LocalData(private val profiles: Profiles, private val account: Account) {
    private val prefs = profiles.local()
    /** What is stored can't be read. It counts as unreadable everywhere below, and nothing is written, taken out or imported. */
    val shut get() = profiles.shut
    private val prefix: String?
        get() = if (account.covered) null else when (account.phase) {
            Phase.READY -> account.ownerScope?.let { it + "." }
            Phase.GUEST -> "guest."
            else -> null
        }
    private var changes by mutableIntStateOf(0)
    /** Drafts count apart, since each letter stores one. What shows a setting or the history would be looked up again for every letter. */
    private var writings by mutableIntStateOf(0)
    /** Waits until this can be read. A covered page would take a draft for missing, and then store that. */
    suspend fun ready() { snapshotFlow { prefix != null }.first { it } }

    fun read(key: String): String? {
        if (key.substringBefore('.') in DRAFT) writings else changes
        val owner = prefix ?: return null
        if (shut) return DAMAGED
        // A value of another kind counts as unreadable, not as missing, since a missing one may be replaced.
        return try { prefs.getString(owner + key, null) } catch (_: ClassCastException) { DAMAGED }
    }

    fun write(key: String, value: String?) = write(key to value)

    /** Stores several values in one step, so none of them is ever on the disk without the others. */
    fun write(vararg values: Pair<String, String?>) {
        val owner = prefix ?: return
        if (shut || values.all { (key, value) -> read(key) == value }) return
        prefs.edit().apply { for ((key, value) in values) putString(owner + key, value) }.apply()
        changes++
        writings++
    }

    /** The list [key], or null when something is stored that is not a list of words. Nothing here replaces such a list. */
    fun lists(key: String) = decodeList(read(key))
    fun list(key: String) = lists(key).orEmpty()
    private fun decodeList(value: String?): List<String>? {
        if (value == null) return emptyList()
        val stored = wholeJson(value) as? JSONArray ?: return null
        return List(stored.length()) { stored.opt(it) as? String ?: return null }
    }

    /** Deliberate local bookmarks use the history entry format, separately from browsing history. */
    private fun savedEntries(text: String?): List<Opened>? {
        val rows = decodeList(text)?.takeIf { it.size <= PHONE_LIMIT } ?: return null
        return parseHistory(rows)?.takeIf { posts ->
            posts.all { it.title.length <= 300 && communityName.matches(it.community) }
        }
    }

    @Composable
    internal fun savedOnPhone(): List<Opened>? {
        val owner = account.owner ?: return null
        val text = read(PHONE_POSTS)
        return remember(owner, text) { savedEntries(text) }
    }

    private val savingPost = Mutex()

    /** Explicit add or remove only. Never evict another saved post, repair damaged data or apply a stale removal. */
    internal suspend fun changeSavedPost(proof: Any, post: Opened, add: Boolean): Boolean {
        if (!savingPost.tryLock()) return false
        try {
            if (account.owner == null || account.stand != proof || shut) return false
            val entries = savedEntries(read(PHONE_POSTS)) ?: return false
            val existing = entries.find { it.id == post.id }
            if (add) {
                if (existing != null || entries.size >= PHONE_LIMIT || !communityName.matches(post.community) ||
                    parseHistory(listOf(post.stored))?.singleOrNull()?.id != post.id) return false
            } else if (existing?.stored != post.stored) return false
            val next = if (add) listOf(post) + entries else entries.filterNot { it.id == post.id }
            if (account.owner == null || account.stand != proof) return false
            return change(PHONE_POSTS) { next.map { it.stored } }
        } finally { savingPost.unlock() }
    }

    /** The history of [owner] as it was last read from [text]. Its [posts] are null when a part of it can't be read. */
    private class Past(val owner: String?, val text: String?, val posts: List<Opened>?) { val ids = posts.orEmpty().mapTo(HashSet()) { it.id } }
    private var past by mutableStateOf(Past(null, null, emptyList()))
    private fun past(owner: String?, text: String?) = Past(owner, text, decodeList(text)?.let(::parseHistory))
    // The last reading stays until the next one is ready, but never past a clear or for somebody else.
    private val opens get() = past.takeIf { it.owner == prefix && read("opened") != null }
    internal val history get() = opens?.posts.orEmpty()
    val openedDamaged get() = opens?.let { it.posts == null } == true
    val openedIds: Set<String> get() = opens?.ids.orEmpty()

    /** Reads the history again, away from the main thread, each time its owner or its stored text changes. */
    suspend fun follow() = snapshotFlow { prefix to read("opened") }.collectLatest { (owner, text) ->
        if (past.owner != owner || past.text != text) past = withContext(Dispatchers.Default) { past(owner, text) }
    }

    /** One post is added to the history at a time, in the order they were opened. */
    private val log = Mutex()
    private var clears = 0
    fun forgetOpened() { clears++; write("opened", null) }

    /** Puts [post] at the head of the history. */
    suspend fun opened(post: Post, held: Held) {
        if (post.gone || post.removed.isNotEmpty()) return
        val entry = applet.opened(post, held)
        log({ read("historyOff") != "true" }) { posts -> (listOf(entry) + posts.filterNot { it.id == entry.id }).take(100) }
    }

    /** Takes one post out of the history. False when it may still be there. */
    suspend fun forget(id: String) = log({ true }) { posts -> posts.filterNot { it.id == id } }

    /** Changes the history away from the main thread. A clear or a change of owner that comes first wins, and then this is false. */
    private suspend fun log(allowed: () -> Boolean, change: (List<Opened>) -> List<Opened>): Boolean {
        val owner = prefix ?: return false
        val clear = clears
        fun still() = prefix == owner && clears == clear && allowed()
        return log.withLock {
            if (!still()) return false
            val text = read("opened")
            val known = past
            val next = withContext(Dispatchers.Default) {
                val posts = (if (known.owner == owner && known.text == text) known else past(owner, text)).posts ?: return@withContext null
                val rows = change(posts)
                Past(owner, JSONArray(rows.map { it.stored }).toString(), rows)
            } ?: return false
            if (!still() || read("opened") != text) return false
            write("opened", next.text)
            past = next
            true
        }
    }

    fun save(key: String, list: List<String>) { if (lists(key) != null) write(key, JSONArray(list).toString()) }

    /** Changes the list [key], and is true once that is on the disk. When it is not, the list is as it was before. */
    suspend fun change(key: String, next: (List<String>) -> List<String>): Boolean = withContext(NonCancellable) {
        val owner = prefix ?: return@withContext false
        val before = read(key)
        save(key, next(lists(key) ?: return@withContext false))
        val now = read(key)
        // Everything that is not on the disk yet goes there with this, and the answer covers all of it.
        val done = withContext(Dispatchers.IO) { prefs.edit().commit() }
        if (!done && prefs.getString(owner + key, null) == now) { prefs.edit().putString(owner + key, before).apply(); changes++ }
        done
    }

    fun remember(key: String, value: String, limit: Int = 20) {
        val next = listOf(value) + list(key).filterNot { it.equals(value, true) }
        save(key, next.take(limit))
    }

    /** The feeds and communities with a view of their own, by the keys they are stored under. */
    fun views(): Map<String, String?> {
        val owner = prefix ?: return emptyMap()
        return prefs.all.filterKeys { it.startsWith(owner + "view.") }.entries.associate { it.key.removePrefix(owner) to it.value as? String }
    }

    fun drafts(): Map<String, String> {
        writings
        val owner = prefix ?: return emptyMap()
        val start = owner + "draft."
        return prefs.all.filterKeys { it.startsWith(start) }.mapKeys { it.key.removePrefix(start) }
            .mapValues { it.value.toString() }
    }

    operator fun get(key: String) = read("draft.$key")

    /** One draft is stored or deleted at a time, so nothing changes between looking at what is there and replacing it. */
    private val lane = Mutex()

    /** Parts of drafts, on the disk in one step, or false. It is never stopped halfway, so what is known of it here stays right. */
    private suspend fun commit(values: Map<String, Any?>): Boolean = withContext(NonCancellable) {
        if (shut) return@withContext false
        val done = withContext(Dispatchers.IO) { prefs.edit().apply { for ((key, value) in values) if (value == null) remove(key) else store(key, value) }.commit() }
        writings++
        done
    }

    /** What is stored under the whole [key], of whatever kind it is. */
    private fun raw(key: String): Any? = try { prefs.getString(key, null) } catch (_: ClassCastException) { prefs.all[key] }

    /**
     * The draft [key] for the page that writes it, or null while nobody is known to be here. An answer to a comment, or an
     * edit of one, names the post in [parent]. [reads] says whether the page can open what is stored.
     */
    fun paper(key: String, parent: String? = null, place: JSONObject? = null, reads: (String) -> Boolean = { true }) =
        prefix?.let { Paper(it, key, parent, place, reads) }

    /**
     * A draft while its page is open. It belongs for good to the [owner] who was here when the page opened, and it only
     * replaces what this page itself read or stored. Words that were stored or deleted elsewhere since then stay so.
     */
    inner class Paper(private val owner: String, private val key: String, private val parent: String?, private val place: JSONObject?, private val reads: (String) -> Boolean) {
        private val stored get() = raw("${owner}draft.$key")
        /** What was stored when this page last read or stored it. */
        private var seen = stored
        /** What this page found can't be opened. It moves to a key of its own, as it is, in the same step that stores the first new words. */
        val damaged = shutIn(seen)
        private fun shutIn(value: Any?) = value != null && (value !is String || !reads(value))
        private var blocked = damaged
        /** The words in [seen], when this page can open them. */
        val text get() = if (blocked) null else seen as String?
        private var waiting = false
        private var dropped = false
        /** Why what the page holds is not on the disk, or nothing when it is. */
        var trouble by mutableStateOf<Trouble?>(null)
            private set
        /** Its owner is here right now. */
        val open get() = prefix == owner
        /** Somebody else is here, or nobody is signed in. */
        private val passed get() = prefix.let { it != null && it != owner }
        /** Something else is stored now than this page knows of. */
        val moved get() = stored != seen

        /**
         * Stores what [words] says now, together with what it answers, and returns it once all of that is on the disk and
         * still what the page holds. Words that changed during the wait are stored again. Before each try the owner, the
         * draft and [still] have to be as they were, else nothing more is written and this is null.
         */
        suspend fun save(still: () -> Boolean = { true }, words: () -> String): String? = lane.withLock {
            repeat(3) {
                if (dropped || !open || !still()) return null
                if (shut) { trouble = Trouble.SHUT; return null }
                if (moved) { trouble = Trouble.MOVED; return null }
                val now = words()
                // Nothing was written, so what can't be opened stays where it is.
                if (blocked && now.isEmpty()) return now
                if (!put(now) || moved) return null
                if (words() == now) return now
            }
            null
        }

        /**
         * Stores [words] once the owner is proven to be here. An edit made while that is not known would be lost otherwise.
         * One wait is enough for all of them, since it stores what the page says by then. It ends without storing anything
         * when somebody else is here.
         */
        suspend fun keep(words: () -> String) {
            while (true) {
                if (!open) {
                    if (waiting) return
                    waiting = true
                    try { snapshotFlow { open || passed }.first { it } } finally { waiting = false }
                }
                if (passed || dropped || save(words = words) != null || open) return
            }
        }

        /** The reader wants what this page holds instead of what was stored or deleted elsewhere. */
        fun claim() { seen = stored; blocked = shutIn(seen); trouble = null }

        /** Deletes it, and nothing of this page is stored afterwards. What was stored elsewhere since then stays. False when it may still be there. */
        suspend fun drop(): Boolean {
            dropped = true
            return lane.withLock { if (!open) false else moved || text == null || put("") }
        }

        private suspend fun put(words: String): Boolean {
            val now = words.ifEmpty { null }
            fun kept(part: String) = raw("$owner$part.$key") as? String
            val values: Map<String, Any?> = if (now == null) DRAFT.associateWith { null } else mapOf(
                "draft" to now,
                "drafted" to (kept("drafted").takeIf { now == seen } ?: System.currentTimeMillis().toString()),
                "parent" to ((if (key.substringAfter(':').startsWith("t1_")) draftDiscussion(key, parent)?.first else null) ?: kept("parent")),
                "place" to (place?.toString() ?: kept("place")))
            val aside = if (blocked) "$DAMAGE$key:${System.currentTimeMillis()}".let { mapOf("${owner}draft.$it" to seen, "${owner}drafted.$it" to System.currentTimeMillis().toString()) } else emptyMap()
            return withContext(NonCancellable) { commit(values.mapKeys { (part) -> "$owner$part.$key" } + aside).also { seen = now; blocked = false; trouble = if (it) null else Trouble.FAILED } }
        }
    }

    /** Some drafts as they were when the reader was asked about them: whose they are, and what each one said. */
    class Chosen internal constructor(internal val owner: String, internal val texts: Map<String, Any?>)
    fun choose(keys: Set<String>) = prefix?.let { owner -> Chosen(owner, keys.associateWith { raw("${owner}draft.$it") }) }

    /** Deletes the drafts that still say what they said when they were [chosen]. Returns those, or null when any of it may still be there. */
    suspend fun discard(chosen: Chosen): Set<String>? = lane.withLock {
        val owner = chosen.owner
        if (prefix != owner) return null
        val same = chosen.texts.filter { (key, text) -> raw("${owner}draft.$key") == text }.keys
        same.takeIf { commit(same.flatMap { key -> DRAFT.map { "$owner$it.$key" to null } }.toMap()) }
    }

    /** When a draft was last changed. */
    fun drafted(key: String) = read("drafted.$key")?.toLongOrNull() ?: 0

    /** What the answer [key] belongs to, when what was stored about that fits the key. */
    fun place(key: String) = read("place.$key")?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { fits(key, read("parent.$key"), it) }

    /**
     * What the answer [key] belongs to when the address stored with it is not clear. The comment stands in the key, and
     * everything stored has to name the same post. The address is made from these two alone.
     */
    fun origin(key: String): JSONObject? {
        if (!key.startsWith("reply:")) return null
        val old = read("place.$key")?.let { runCatching { JSONObject(it) }.getOrNull() }
        val id = key.substringAfter(':')
        val posts = listOfNotNull(id.takeIf { it.startsWith("t3_") }, read("parent.$key"), old?.optString("post")).filter { it.isNotEmpty() }.distinct()
        val (post, comment) = draftDiscussion(key, posts.singleOrNull() ?: return null) ?: return null
        if (old != null && old.optString("id").let { it.isNotEmpty() && it != id }) return null
        val path = "/comments/${post.drop(3)}/" + if (comment.isEmpty()) "" else "comment/${comment.drop(3)}/"
        return JSONObject().put("id", id).put("post", post).put("path", path)
            .put("sub", old?.optString("sub").orEmpty()).put("title", old?.optString("title").orEmpty()).put("author", old?.optString("author").orEmpty())
    }

    private fun fits(key: String, parent: String?, place: JSONObject): Boolean {
        val post = place.optString("post")
        val (thread, comment) = draftDiscussion(key, parent ?: post) ?: return false
        return key.startsWith("reply:") && post == thread && place.optString("id") == comment.ifEmpty { thread } && answers(place.optString("path"), thread, comment)
    }
}

/** Why the words on a page are not stored: the disk took none, another place has changed the draft since, or what is stored can't be read. */
enum class Trouble { FAILED, MOVED, SHUT }

/** Stands for a stored value that is not text. No list and no setting reads like this. */
private const val DAMAGED = "\u0000"

/** Starts the key of a draft that no page could open. */
internal const val DAMAGE = "damaged:"

/** The parts one draft is stored in. */
private val DRAFT = listOf("draft", "drafted", "parent", "place")
