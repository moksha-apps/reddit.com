package applet

import java.net.URI

/** Equal endpoints pause alerts for the whole day. The end minute itself is outside quiet hours. */
fun quietAt(start: Int, end: Int, minute: Int): Boolean =
    if (start < end) minute in start until end else minute >= start || minute < end

private val redditRoutes = Regex("/(?:(?:r|u|user)/[A-Za-z0-9_-]{1,50}(?:/comments/[a-z0-9]+(?:/[A-Za-z0-9_%-]+(?:/[a-z0-9]+)?)?)?|comments/[a-z0-9]+)/?")

/** Accept named discussions, profiles and communities. Drop tracking fields and fragments. */
fun readingPath(address: String): String? {
    if (address.length > 4096) return null
    val uri = runCatching { URI(address) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1 || uri.isOpaque) return null
    val path = uri.rawPath ?: return null
    if (uri.host == "redd.it" && path.matches(Regex("/[a-z0-9]+/?"))) return "/comments/" + path.trim('/')
    if (uri.host !in setOf("reddit.com", "www.reddit.com") || !redditRoutes.matches(path)) return null
    return path
}

private val customPath = Regex("/user/([A-Za-z0-9_-]+)/m/[A-Za-z0-9_]+/?")

/** Only offer changes to a new copy when Reddit identified a different feed owned by this account. */
fun copyDestination(path: String, source: String, owner: String): String? {
    val match = customPath.matchEntire(path) ?: return null
    if (!match.groupValues[1].equals(owner, true) || path.trimEnd('/').equals(source.trimEnd('/'), true)) return null
    return path.trimEnd('/') + "/"
}

/** Only access refusals should put the original page ahead of retry. */
fun guestRefusal(status: String, code: Int): String? = when {
    status == "gate" -> "Open the community on Reddit to review its notice."
    status == "error" && code == 401 -> "Reddit requires sign-in for this page."
    status == "error" && code == 403 -> "Reddit restricted this list in the app. You can check the original page on Reddit."
    else -> null
}

private val communityInput = Regex("(?:/?[rR]/)?([A-Za-z0-9_]{2,21})/?")
private val specialFeeds = setOf("popular", "all", "mod", "random", "randnsfw", "friends")

/** A single community name, never a URL, a combined feed or a special Reddit route. */
fun communityName(input: String): String? {
    val name = communityInput.matchEntire(input.trim())?.groupValues?.get(1) ?: return null
    return name.takeUnless { it.lowercase() in specialFeeds }
}
