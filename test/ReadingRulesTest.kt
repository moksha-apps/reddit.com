package applet

fun main() {
    for (minute in 0 until 24 * 60) {
        check(quietAt(1320, 420, minute) == (minute < 420 || minute >= 1320))
        check(quietAt(60, 90, minute) == (minute in 60..89))
        check(quietAt(540, 540, minute))
    }
    check(readingPath("https://redd.it/abc123") == "/comments/abc123")
    val path = "/r/test/comments/abc123/example/comment1/"
    check(readingPath("https://www.reddit.com$path?source=example#fragment") == path)
    check(readingPath("https://reddit.com/r/example/") == "/r/example/")
    check(readingPath("https://reddit.com/user/example") == "/user/example")
    for (address in listOf(
        "https://www.reddit.com/settings/account", "file:///r/test", "https://other.invalid/r/test", "https://www.reddit.com.attacker.invalid/r/test",
        "https://example@www.reddit.com/r/test", "https://www.reddit.com:8443/r/test",
        "https://www.reddit.com/r/test/submit/", "https://www.reddit.com/message/compose/",
        "https://www.reddit.com/r/test%2Fsubmit", "https://www.reddit.com/r/test/../login",
    )) check(readingPath(address) == null)
    println("Quiet hours and incoming routes passed")
}
