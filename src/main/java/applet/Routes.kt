package applet

import android.content.Intent
import android.net.Uri
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.MokshaSettings
import computer.nirvana.moksha.runtime.WebsiteSheet
import kotlinx.coroutines.launch

private val HOSTS = setOf("reddit.com", "www.reddit.com", "old.reddit.com", "new.reddit.com", "np.reddit.com", "sh.reddit.com", "m.reddit.com")

private val itemId = Regex("[a-z0-9]+")
private val profile = Regex("[a-zA-Z0-9_-]{1,50}")

/** Match only destinations this reader can represent. A link never initiates an action. */
fun screenAt(path: String, query: (String) -> String? = { null }): Screen? {
    if (path.length > 4096) return null
    val parts = path.trim('/').let { if (it.isEmpty()) emptyList() else it.split('/') }
    if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
    fun at(index: Int) = parts.getOrNull(index).orEmpty()
    val kind = at(0).lowercase()
    val sub = communityName(at(1))
    fun period(fallback: Span) = Span.entries.find { it.name.equals(query("t"), true) } ?: fallback
    fun search(inside: String): Screen? {
        val type = query("type")?.lowercase().orEmpty()
        val find = when (type) {
            "", "link" -> Find.POSTS
            "sr" -> Find.COMMUNITIES
            "comment" -> Find.COMMENTS
            "user" -> Find.PEOPLE
            else -> Find.entries.find { it.name.equals(type, true) } ?: return null
        }
        val rank = Rank.entries.find { it.name.equals(query("sort"), true) } ?: Rank.RELEVANCE
        val initial = if (find == Find.COMMENTS && rank in setOf(Rank.COMMENTS, Rank.HOT)) Rank.RELEVANCE else rank
        val text = query("q").orEmpty()
        if (text.length > 2_000) return null
        return SearchScreen(text, inside, find, initialRank = initial, initialSpan = period(Span.ALL))
    }
    // Both /comments/id/title/comment and /r/name/comments/id/comment/comment carry a specific target.
    fun thread(start: Int, community: String = ""): Screen? {
        val id = at(start)
        if (!itemId.matches(id) || parts.size > start + 3) return null
        val segment = at(start + 2)
        val reference = query("comment").orEmpty().removePrefix("t1_")
        if (segment.isNotEmpty() && reference.isNotEmpty() && segment != reference) return null
        val comment = segment.ifEmpty { reference }
        if (comment.isNotEmpty() && !itemId.matches(comment)) return null
        val sort = query("sort")
        val order = if (sort.equals("best", true)) Order.CONFIDENCE else Order.entries.find { it.name.equals(sort, true) }
        return ThreadScreen("t3_$id", community, comment, initialOrder = order.takeIf { comment.isEmpty() })
    }
    return when {
        parts.isEmpty() || kind == "r" && parts.size == 2 && at(1).equals("all", true) -> HomeScreen(Feed.FOR_YOU)
        kind == "news" && parts.size == 1 -> HomeScreen(Feed.NEWS)
        kind == "explore" && parts.size == 1 || parts == listOf("best", "communities", "1") -> DiscoverScreen(linked = true)
        kind == "notifications" && parts.size == 1 -> InboxScreen("notifications")
        kind == "message" && parts.size == 2 && at(1) in setOf("inbox", "messages", "unread", "sent") -> InboxScreen(at(1))
        kind == "search" && parts.size == 1 -> search("")
        kind == "comments" -> thread(1)
        kind == "r" && parts.size in 2..3 && (sub != null || at(1).equals("popular", true)) &&
            (at(2).isEmpty() || Sort.entries.any { it.name.equals(at(2), true) }) -> {
            val order = at(2).ifEmpty { query("sort").orEmpty() }
            val sort = if (order.isEmpty()) Sort.BEST else Sort.entries.find { it.name.equals(order, true) } ?: return null
            val time = if (sort == Sort.TOP) period(Span.DAY) else Span.DAY
            if (sub == null) HomeScreen(Feed.POPULAR, sort, time) else CommunityScreen(sub, sort, time)
        }
        kind == "r" && sub != null && at(2) == "comments" -> thread(3, sub)
        kind == "r" && sub != null && at(2) == "wiki" && at(3) != "revisions" && query("show_source") == null -> WikiScreen(sub, parts.drop(3).joinToString("/").ifEmpty { "index" })
        kind == "message" && parts.size == 2 && at(1) == "compose" -> {
            val to = query("to")?.trim('/').orEmpty()
            val recipient = when {
                to.isEmpty() -> ""
                to.startsWith("u/") && profile.matches(to.drop(2)) -> to
                to.startsWith("r/") && communityName(to) != null -> to
                profile.matches(to) -> "u/$to"
                else -> return null
            }
            MessageScreen(recipient, query("subject").orEmpty())
        }
        kind == "r" && sub != null && at(2) == "search" && parts.size == 3 -> search(sub)
        (kind == "u" || kind == "user") && profile.matches(at(1)) -> when {
            at(2) == "comments" && parts.size > 3 -> thread(3, "u_${at(1)}")
            parts.size == 2 || parts.size == 3 && at(2) in Part.entries.map { it.path } -> ProfileScreen(at(1), Part.entries.find { it.path == at(2) } ?: Part.ALL)
            at(2) == "m" && parts.size == 4 -> CustomScreen("/user/${at(1)}/m/${at(3)}/", at(3))
            else -> null
        }
        else -> null
    }
}

/** Where a link really leads. Reddit shows its own pictures on a page whose address holds theirs, and that could be any other. */
fun destination(link: String): Uri {
    val uri = Uri.parse(if (link.startsWith("/")) Site.ORIGIN + link else link)
    val inner = if (uri.host?.lowercase() in HOSTS && uri.userInfo == null && uri.port == -1 && uri.path == "/media") uri.getQueryParameter("url") else null
    return inner?.let(Uri::parse)?.takeIf { it.isHierarchical && it.path != "/media" } ?: uri
}

/** Opens the one place an unclear row leads to. It was not what the row says it is, so anything outside Reddit is named and asked about first. */
fun App.wander(row: Stray) = route(row.path, null, unsure = true)

/** Opens any link: here when the applet draws it, on Reddit when only Reddit does, and in a browser otherwise. */
fun App.follow(link: String) = route(link, null)

fun App.article(post: Post, link: String = post.url) = route(link, post)

private fun App.route(link: String, post: Post?, unsure: Boolean = false) {
    linked?.let { it.leave { route(link, post, unsure) }; return }
    val uri = destination(link)
    val host = uri.host?.lowercase().orEmpty()
    val path = uri.path.orEmpty()
    when {
        uri.scheme != "https" && uri.scheme != "http" -> tell("This link can’t be opened here")
        host.isEmpty() || uri.userInfo != null -> tell("This web address is invalid")
        host in HOSTS && uri.port == -1 -> {
            val screen = if (path.trim('/') == "saved") live?.account?.self?.let { ProfileScreen(it.name, Part.SAVED) }
                else screenAt(path, uri::getQueryParameter)
            if (screen != null) open(screen) else reveal(path + (uri.encodedQuery?.let { "?$it" } ?: ""), "Reddit")
        }
        host == "redd.it" && uri.port == -1 && itemId.matches(path.trim('/')) -> open(ThreadScreen("t3_${path.trim('/')}"))
        (host == "i.redd.it" || host == "preview.redd.it") -> open(ViewerScreen(listOf(Still(uri.toString(), "", uri.toString(), 0, 0))))
        unsure || live?.data?.read("askLinks") == "true" -> ask("Open an outside link?", "Continue to $host", "Open") { away(uri.toString(), post) }
        else -> away(uri.toString(), post)
    }
}

/** Outside pages use the runtime's isolated browser. Leave the source intact on refusal or cancellation. */
fun App.away(address: String, post: Post? = null) {
    val active = live ?: return
    if (active.data.read("browserLinks") == "true") { browse(address); return }
    val source = visits.top
    val proof = active.account.stand ?: return
    val discussion = post != null && active.data.read("articleThread") == "true"
    val title = if (discussion || source is ThreadScreen) "Discussion" else visits.tab.label
    playback.stop()
    scope.launch {
        val sheet = WebsiteSheet(title, color = palette.page.argb(), accent = palette.accent.argb())
        if (live !== active || visits.top !== source || active.account.stand != proof) return@launch
        val panel = post?.takeUnless { it.promoted || it.gone }?.let { ArticlePanel(this@away, active, source, it, discussion) }
        val size = if (active.data.read("articleReader") == "true") (19 * appearance.textSize.scale).toInt().coerceIn(16, 30) else 0
        val shown = try { active.session.openLink(MAIN, address, sheet, panel, size) } catch (_: ClientFailure) { false }
        if (live !== active || visits.top !== source || proof != active.account.stand || active.account.covered) return@launch
        if (!shown) {
            if (!MokshaSettings.engine(context).supportsOutsideLinks)
                tell("Outside links need Android System WebView.", "Moksha Settings") { MokshaSettings.show(context) }
            else tell("This page didn’t load. The site may be down for a moment.", "Open in your browser") { browse(address) }
        } else if (panel?.view?.isAttachedToWindow != true && post != null && discussion && (source as? ThreadScreen)?.id != post.id) {
            open(ThreadScreen(post.id, post.sub, start = post))
        }
    }
}

/** Hands an outside page to the reader's own browser. */
private fun App.browse(address: String) {
    playback.stop()
    val open = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)
    if (runCatching { context.startActivity(open) }.isFailure) tell("No browser could open this link")
}
