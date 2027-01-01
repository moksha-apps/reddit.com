package applet

import android.content.Intent
import android.net.Uri
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.MokshaSettings
import computer.nirvana.moksha.runtime.WebsiteSheet
import kotlinx.coroutines.launch

private val HOSTS = setOf("reddit.com", "www.reddit.com", "old.reddit.com", "new.reddit.com", "np.reddit.com", "sh.reddit.com", "m.reddit.com")

/** The screen that shows a path of Reddit, or null when the applet does not draw it. */
fun screenAt(path: String, query: (String) -> String? = { null }): Screen? {
    val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
    fun at(index: Int) = parts.getOrNull(index).orEmpty()
    val kind = at(0).lowercase()
    return when {
        parts.isEmpty() -> null
        kind == "search" -> query("q")?.let { SearchScreen(it) }
        kind == "comments" && parts.size > 1 -> ThreadScreen("t3_${at(1)}")
        kind == "r" && parts.size == 2 && at(1).lowercase() !in setOf("popular", "all", "mod", "random") -> CommunityScreen(at(1))
        kind == "r" && at(2) == "comments" && parts.size > 3 -> thread(at(1), at(3), at(4), at(5))
        kind == "r" && at(2) == "wiki" && at(3) != "revisions" && query("show_source") == null -> WikiScreen(at(1), parts.drop(3).joinToString("/").ifEmpty { "index" })
        kind == "message" && at(1) == "compose" -> query("to")?.let { MessageScreen(if (it.contains('/')) it.trim('/') else "u/$it", query("subject").orEmpty()) }
        kind == "r" && at(2) == "search" -> query("q")?.let { SearchScreen(it, at(1)) }
        kind == "u" || kind == "user" -> when {
            at(2) == "comments" && parts.size > 3 -> thread("u_${at(1)}", at(3), at(4), at(5))
            parts.size == 2 || parts.size == 3 && at(2) in Part.entries.map { it.path } -> ProfileScreen(at(1), Part.entries.find { it.path == at(2) } ?: Part.ALL)
            at(2) == "m" && parts.size == 4 -> CustomScreen("/user/${at(1)}/m/${at(3)}/", at(3))
            else -> null
        }
        else -> null
    }
}

// The slug of a title comes before the comment. New links say "comment" in its place.
private fun thread(sub: String, id: String, slug: String, comment: String) = ThreadScreen("t3_$id", sub, comment.takeIf { slug.isNotEmpty() && Regex("[a-z0-9]+").matches(it) }.orEmpty())

/** Where a link really leads. Reddit shows its own pictures on a page whose address holds theirs, and that could be any other. */
fun destination(link: String): Uri {
    val uri = Uri.parse(if (link.startsWith("/")) Site.ORIGIN + link else link)
    val inner = if (uri.host?.lowercase() in HOSTS && uri.path == "/media") uri.getQueryParameter("url") else null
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
        host in HOSTS -> {
            val screen = screenAt(path, uri::getQueryParameter)
            if (screen != null) open(screen) else reveal(path + (uri.encodedQuery?.let { "?$it" } ?: ""), "Reddit")
        }
        host == "redd.it" && path.length > 1 -> open(ThreadScreen("t3_${path.trim('/')}"))
        (host == "i.redd.it" || host == "preview.redd.it") -> open(ViewerScreen(listOf(Still(uri.toString(), "", uri.toString(), 0, 0))))
        host.isEmpty() || uri.userInfo != null -> tell("This web address is invalid")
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
