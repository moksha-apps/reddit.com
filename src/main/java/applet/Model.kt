package applet

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

/** One thing a list can show, as the page module describes it. */
sealed interface Row { val id: String }

/** A picture in the sizes Reddit offers. Its addresses are signed, so no other size can be asked for. */
@Immutable
data class Still(val url: String, val small: String, val full: String, val width: Int, val height: Int, val text: String = "", val link: String = "", val also: List<String> = emptyList()) {
    val ratio get() = if (width > 0 && height > 0) width.toFloat() / height else 0f
    /** Its address says it is too small to fill a card. */
    val tiny = Regex("[?&]width=(\\d+)").find(url)?.let { it.groupValues[1].toInt() < 400 } ?: false
}

@Immutable
data class Cut(val url: String, val width: Int, val height: Int) {
    /** What people call its quality, such as 720 for 720p. */
    val short get() = minOf(width, height)
}

sealed interface Media
@Immutable data class Video(val poster: String, val cuts: List<Cut>, val source: String, val captions: String, val ratio: Float, val seconds: Int, val silent: Boolean) : Media
@Immutable data class Stills(val items: List<Still>) : Media
@Immutable data class Preview(val items: List<Still>, val from: String) : Media

@Immutable data class Option(val id: String, val text: String, val votes: Long, val chosen: Boolean)
@Immutable data class Poll(val open: Boolean, val options: List<Option>, val total: Long, val ends: Long)
/** The first post inside a crosspost. A warning is null where Reddit does not say. */
@Immutable data class Cross(val id: String, val path: String, val sub: String, val title: String, val media: Media?, val text: String, val nsfw: Boolean?, val spoiler: Boolean?)

@Immutable
data class Post(
    override val id: String, val type: String, val title: String, val path: String, val url: String,
    val author: String, val authorId: String, val gone: Boolean, val sub: String, val subName: String, val subId: String, val icon: String,
    val score: Long, val hidden: Boolean, /** Null where Reddit does not say. */ val comments: Long?, val awards: Int, val ratio: Float, val at: Long, val domain: String, val flair: String,
    /** Its warnings, or null where Reddit does not say. */
    val nsfw: Boolean?, val spoiler: Boolean?, val locked: Boolean, val pinned: Boolean, val archived: Boolean, val removed: String,
    val vote: Int?, val saved: Boolean, val followed: Boolean, val replies: Boolean, val crosspostable: Boolean,
    /** Why Reddit suggested it, or empty when it did not. */
    val suggested: String,
    val text: String, val body: List<Block>?, val cut: Boolean, val media: Media?, val poll: Poll?, val cross: Cross?,
    val story: String, val affiliate: Boolean, val promoted: Boolean,
) : Row {
    /** The post is on someone's own page and not in a community. */
    val personal get() = subName.startsWith("u/")
}

/** A comment on its own, with the thread it belongs to. */
@Immutable
data class Said(override val id: String, val path: String, val title: String, val post: String, val sub: String, val icon: String,
                val author: String, val at: Long, val score: Long, val vote: Int?, val text: String) : Row

/** A [post] from the copy of [feed] on this phone, which was made [at] that time. It isn't a post of Reddit's lists, so nothing there takes it for one. */
@Immutable
class KeptPost(val post: Post, val at: Long, val feed: Feed) : Row { override val id get() = post.id }

/** A post as the page wrote it for keeping on the phone. */
class Copied(override val id: String, val text: String) : Row

/** A post as search shows it. */
@Immutable
data class Found(override val id: String, val path: String, val title: String, val sub: String, val subName: String, val icon: String, val at: Long,
                 val score: Long, val comments: Long?, val image: String, val ratio: Float, val nsfw: Boolean?, val spoiler: Boolean?) : Row

/** A row of a thread. Rows come in reading order, and [depth] says what belongs under what. */
sealed interface Branch : Row { val parent: String; val depth: Int }

@Immutable
data class Remark(override val id: String, override val parent: String, val post: String, val author: String, val avatar: String, val at: Long,
                  val edited: Boolean, val score: Long, val hidden: Boolean, override val depth: Int, val vote: Int?, val op: Boolean, val mod: Boolean,
                  val admin: Boolean, val pinned: Boolean, val locked: Boolean, val flair: String, val path: String, val saved: Boolean, val followed: Boolean, val replies: Boolean, val folded: Boolean,
                  val gone: Boolean, val body: List<Block>, val cut: Boolean) : Branch

/** More replies wait here. The page takes them with the form it gave. */
@Immutable data class More(override val id: String, override val parent: String, override val depth: Int, val at: String, val form: String, val count: Int) : Branch
/**
 * A post or comment, as [what] says, whose links do not all name it. It can only be opened at the one place they lead to.
 * [path] is empty when there is none, or when they lead to [several].
 */
@Immutable data class Stray(override val id: String, override val parent: String, override val depth: Int, val what: String, val path: String, val several: Boolean) : Branch {
    val title get() = "A $what with an unclear link"
    /** The ID of the post or comment itself. */
    val of get() = id.removePrefix("stray:")
    /** Where a tap leads, by the name of the website. */
    val host = if (path.isEmpty()) "" else destination(path).host?.removePrefix("www.").orEmpty()
    val detail get() = when {
        several -> "Its links lead to different places, so it can’t be opened here."
        host.isEmpty() -> "Reddit gave no usable link for it, so it can’t be opened here."
        else -> "Leads to $host. That link doesn’t match it, so you can’t vote here."
    }
}
/** The thread goes on at its own address. */
@Immutable data class Deeper(override val id: String, override val parent: String, override val depth: Int, val path: String) : Branch

@Immutable
data class About(override val id: String, val name: String, val title: String, val text: String, val members: Long, val here: Long, val at: Long, val icon: String, val banner: String,
                 val type: String, val nsfw: Boolean, val quarantine: Boolean, val joined: Boolean?, val favorite: Boolean?, val muted: Boolean?, val level: String,
                 val banned: Boolean, val moderator: Boolean, val closed: Boolean, val note: String, val wiki: Boolean) : Row
@Immutable data class Body(override val id: String, val body: List<Block>) : Row
@Immutable data class Rule(override val id: String, val title: String, val body: List<Block>) : Row
@Immutable data class Person(override val id: String, val name: String, val icon: String, val karma: Long, val role: String = "") : Row
/** One page of a community's wiki. */
@Immutable data class Leaf(override val id: String, val name: String, val page: String) : Row
@Immutable data class Community(override val id: String, val name: String, val icon: String, val text: String, val weekly: Long, val joined: Boolean?, val favorite: Boolean?, val muted: Boolean?, val members: Long = 0) : Row
@Immutable data class Custom(override val id: String, val name: String, val path: String, val icon: String, val count: Int, val added: Boolean) : Row
@Immutable data class Topic(override val id: String, val name: String, val path: String) : Row
@Immutable data class Heading(override val id: String, val title: String) : Row
@Immutable
data class Profile(override val id: String, val name: String, val place: String, val title: String, val text: String, val at: Long, val icon: String, val banner: String, val karma: Long,
                   val posts: Long, val comments: Long, val followers: Long, val followed: Boolean?, val blocked: Boolean?, val follows: Boolean,
                   val admin: Boolean, val nsfw: Boolean) : Row
@Immutable data class Trophy(override val id: String, val name: String, val icon: String, val text: String) : Row
@Immutable data class Notice(override val id: String, val path: String, val icon: String, val title: String, val text: String, val at: Long, val fresh: Boolean) : Row
@Immutable data class Message(override val id: String, val title: String, val author: String, val sub: String, val at: Long, val fresh: Boolean, val path: String, val body: List<Block>, val reply: Boolean, val to: String, val thread: String = "") : Row
@Immutable data class Flair(override val id: String, val text: String, val color: String, val light: Boolean) : Row
@Immutable data class Me(override val id: String, val icon: String, val karma: Long) : Row
/** The number on the bell. */
@Immutable data class Bell(override val id: String, val count: Int) : Row
/** One page of settings. Reddit decides the [fixed] ones itself. */
class Values(override val id: String, val values: JSONObject, val fixed: Set<String>) : Row
@Immutable data class Choice(override val id: String, val title: String, val options: List<String>, val chosen: String) : Row

fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)
fun <T> JSONArray?.each(read: (JSONObject) -> T?): List<T> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it)?.let(read) }
fun JSONArray?.words(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }

/** A new video that Reddit has not finished yet. Until then Reddit gives it out as a link. */
val Post.waits get() = domain == "v.redd.it" && media is Preview

private fun still(from: JSONObject) = Still(from.text("u"), from.text("s"), from.text("full").ifEmpty { from.text("u") }, from.optInt("w"), from.optInt("h"), from.text("text"), from.text("link"), from.optJSONArray("also").words())

private fun media(from: JSONObject): Media? {
    val items = from.optJSONArray("items").each(::still).filter { it.url.isNotEmpty() }
    return when (from.text("t")) {
        "video" -> {
            val (width, height) = from.optDouble("w", .0) to from.optDouble("h", .0)
            val ratio = from.optDouble("ratio", .0).takeIf { it > 0 } ?: if (width > 0 && height > 0) width / height else 16 / 9.0
            Video(from.text("poster"), from.optJSONArray("films").each { Cut(it.text("u"), it.optInt("w"), it.optInt("h")) }, from.text("src"), from.text("captions"), ratio.toFloat(), from.optInt("seconds"), from.optBoolean("silent"))
        }
        "gallery", "image" -> Stills(items).takeIf { items.isNotEmpty() }
        "link" -> Preview(items, from.text("from"))
        else -> null
    }
}

/** Yes, no, or null when the page did not know. */
private fun JSONObject.maybe(name: String): Boolean? = opt(name) as? Boolean

/** Turns what the page sent into a row. Run it away from the main thread. A row this version does not know is left out. */
fun row(o: JSONObject): Row? {
    val id = o.text("id")
    fun s(name: String) = o.text(name)
    fun n(name: String) = o.optLong(name)
    fun maybeCount(name: String) = (o.opt(name) as? Number)?.toLong()
    fun b(name: String) = o.optBoolean(name)
    fun maybe(name: String) = o.maybe(name)
    fun vote() = if (o.isNull("vote")) null else o.optInt("vote")
    return when (s("k")) {
        "post" -> Post(id, s("type"), s("title"), s("path"), s("url"), s("author"), s("authorId"), b("gone"), s("sub"), s("subName"), s("subId"), s("icon"),
            n("score"), b("hidden"), maybeCount("comments"), o.optInt("awards"), o.optDouble("ratio", .0).toFloat(), n("at"), s("domain"), s("flair"),
            maybe("nsfw"), maybe("spoiler"), b("locked"), b("pinned"), b("archived"), s("removed"), vote(), b("saved"), b("followed"), b("replies"), b("crosspostable"),
            s("suggested"), s("text"), o.optJSONArray("body")?.let(::blocks), b("cut"), o.optJSONObject("media")?.let(::media),
            o.optJSONObject("poll")?.let { poll -> Poll(poll.optBoolean("open"), poll.optJSONArray("options").each { Option(it.text("id"), it.text("text"), it.optLong("votes"), it.optBoolean("chosen")) }, poll.optLong("total"), poll.optLong("ends")) },
            o.optJSONObject("cross")?.let { Cross(it.text("id"), it.text("path"), it.text("sub"), it.text("title"), it.optJSONObject("media")?.let(::media), it.text("text"), it.maybe("nsfw"), it.maybe("spoiler")) },
            s("story"), b("affiliate"), b("promoted"))
        "kept" -> o.optJSONObject("row")?.let { Copied(id, it.toString()) }
        "said" -> Said(id, s("path"), s("title"), s("post"), s("sub"), s("icon"), s("author"), n("at"), n("score"), vote(), s("text"))
        "found" -> Found(id, s("path"), s("title"), s("sub"), s("subName"), s("icon"), n("at"), n("score"), maybeCount("comments"), s("image"),
            if (n("w") > 0 && n("h") > 0) n("w").toFloat() / n("h") else 1f, maybe("nsfw"), maybe("spoiler"))
        "comment" -> Remark(id, s("parent"), s("post"), s("author"), s("avatar"), n("at"), b("edited"), n("score"), b("hidden"), o.optInt("depth"), vote(), b("op"), b("mod"),
            b("admin"), b("pinned"), b("locked"), s("flair"), s("path"), b("saved"), b("followed"), b("replies"), b("folded"), b("gone"), blocks(o.optJSONArray("body")), b("cut"))
        "more" -> More(id, s("parent"), o.optInt("depth"), s("at"), o.optJSONObject("form")?.toString() ?: "{}", o.optInt("count"))
        "stray" -> Stray(id, s("parent"), o.optInt("depth"), s("what"), s("path"), o.optBoolean("several"))
        "deeper" -> Deeper(id, s("parent"), o.optInt("depth"), s("path"))
        "about" -> About(id, s("name"), s("title"), s("text"), n("members"), n("here"), n("at"), s("icon"), s("banner"), s("type"), b("nsfw"), b("quarantine"), maybe("joined"), maybe("favorite"),
            maybe("muted"), s("level"), b("banned"), b("moderator"), b("closed"), s("note"), b("wiki"))
        "text" -> Body(id, blocks(o.optJSONArray("body")))
        "rule" -> Rule(id, s("title"), blocks(o.optJSONArray("body")))
        "person" -> Person(id, s("name"), s("icon"), n("karma"), s("role"))
        "leaf" -> Leaf(id, s("name"), s("page"))
        "community" -> Community(id, s("name"), s("icon"), s("text"), n("weekly"), maybe("joined"), maybe("favorite"), maybe("muted"), n("members"))
        "custom" -> Custom(id, s("name"), s("path"), s("icon"), n("count").toInt(), b("added"))
        "topic" -> Topic(id, s("name"), s("path"))
        "heading" -> Heading(id, s("title"))
        "profile" -> Profile(id, s("name"), s("place"), s("title"), s("text"), n("at"), s("icon"), s("banner"), n("karma"), n("posts"), n("comments"), n("followers"), maybe("followed"), maybe("blocked"),
            b("follows"), b("admin"), b("nsfw"))
        "trophy" -> Trophy(id, s("name"), s("icon"), s("text"))
        "notice" -> Notice(id, s("path"), s("icon"), s("title"), s("text"), n("at"), b("fresh"))
        "message" -> Message(id, s("title"), s("author"), s("sub"), n("at"), b("fresh"), s("path"), blocks(o.optJSONArray("body")), b("reply"), s("to"), s("thread"))
        "flair" -> Flair(id, s("text"), s("color"), b("light"))
        "me" -> Me(id, s("icon"), n("karma"))
        "bell" -> Bell(id, n("count").toInt())
        "values" -> Values(id, o.optJSONObject("values") ?: JSONObject(), o.optJSONArray("fixed").words().toSet())
        "choice" -> Choice(id, s("title"), o.optJSONArray("options").words(), s("chosen"))
        else -> null
    }
}
