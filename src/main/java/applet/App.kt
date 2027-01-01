package applet

import android.content.ClipData
import android.content.ClipboardManager
import android.app.Activity
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.*
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.WebsiteSheet
import computer.nirvana.moksha.sdk.BrowserLane
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/**
 * One visited page. A new screen is a class with its own file: open it with [App.open].
 * Its scroll and choices live here, so they are still there when the reader comes back to it.
 */
@Stable
interface Screen {
    val key: String
    /** The address on Reddit that shows the same thing, or "" when there is none. */
    val address: String get() = ""
    @Composable fun Draw(app: App, live: Live)
    /** The page fills the screen, without the bottom bar. */
    val bare: Boolean get() = false
    /** A phone shows no bottom bar here, though a wide screen may keep its rail, as beside a search that is being written. */
    val low: Boolean get() = bare
    /** The page comes up from the bottom, as the composer does, instead of in from the side. */
    val rises: Boolean get() = false
    /** The page lets the one below show through, as a photo does while it is dragged away. It fades in and out. */
    val clear: Boolean get() = false
    /** A picture reaches under the clock, so the page draws there itself and the clock is white. */
    val tall: Boolean get() = false
    /** Back closes something inside the page first. False when there is nothing to close. */
    fun back(app: App): Boolean = false
    /** Back may do something inside the page first, so the page does not follow the finger. */
    val steady: Boolean get() = false
    /** The same tab was tapped again at its first page. */
    suspend fun top(app: App) {}
    /** The reader left this page for good. */
    fun close(app: App) {}
}

/** Something to be sure about before it happens. */
class Question(val title: String, val text: String, val yes: String, val no: String = "Cancel", val danger: Boolean = false, val not: () -> Unit = {}, val can: () -> Boolean = { true }, val form: (@Composable () -> Unit)? = null, val run: () -> Unit)

class Toast(val text: String, val action: String?, val glyph: Glyph?, val run: () -> Unit)

/** What the applet holds while one session is open. */
@Stable
class Live(private val app: App, val session: Session, val scope: CoroutineScope, mountAction: suspend () -> Unit) {
    // Mounting starts a second home page. Guest startup needs only the main one.
    val actionPage = scope.async(start = CoroutineStart.LAZY) {
        try { mountAction(); true }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
    }
    val account: Account = Account(session, scope, { app.closeWebsite() }, { app.playback.silence(); app.exports.stop(); offline.stop(); app.recording?.invoke() }) { app.forget() }
    val reader = Reader(session, account)
    val journal = Journal(session)
    val desk = Desk(session, account, scope, actionPage)
    val actions = Actions(app, session, account, journal, scope, desk) { app.tell(it) }
    val marks = Marks(app, this)
    val mine = Mine(this)
    val alerts = Alerts(app, this)
    val inbox = Unread(this)
    val data = LocalData(app.profiles, account)
    val offline: Offline = Offline(app, this)
    val recents = Recents(this, app.profiles.handle == null)
    val drafts get() = data
    /** Home has its first posts, or knows that they did not come. */
    var fed by mutableStateOf(false)
    init { scope.launch { data.follow() } }
    /** Waits until no page moves. */
    suspend fun rest() = app.visits.rest()
}

/** The page that opens at real addresses: for a comment, a new post, and Reddit itself. One use at a time. */
class Desk(private val session: Session, private val account: Account, private val scope: CoroutineScope,
           private val actionPage: Deferred<Boolean>) {
    /** The picker, signed-in controls and explicit website visits share this one navigable page. */
    val lane = BrowserLane()
    /** The address the page was last sent to and stands ready at. */
    private var at = ""

    /** Opens [path] and proves there that it is still the same person. */
    suspend fun open(path: String, wanted: () -> Boolean): Boolean {
        if (!wanted() || !actionPage.await() || !wanted()) return false
        if (path == at && proven()) return wanted()
        left()
        return try {
            // The page that is still open can prove the account too, until the new one takes its place.
            val old = visit(session, "mark", 400) { true }
            if (!wanted() || !session.loadPath(ACTION, path)) return false
            visit(session, "mark", 20_000) { it != old } ?: return false
            val ready = withTimeoutOrNull(20_000) { while (wanted() && !proven()) delay(200); wanted() } == true
            if (ready) at = path
            ready
        } catch (_: ClientFailure) { false }
    }

    private suspend fun proven(): Boolean = try {
        val proof = account.proof.value
        val owner = if (proof != 0L) session.accountScope(MAIN) else null
        owner != null && session.verifyAccount(ACTION) && session.accountScope(ACTION) == owner && proof == account.proof.value
    } catch (_: ClientFailure) { false }
    /** The page is not used again as it stands. */
    fun left() { at = "" }
    fun again() { if (at.isNotEmpty()) scope.launch { withTimeoutOrNull(12_000) { while (!proven()) delay(150) } } }
}

@Stable
class App(val context: Activity, val appearance: Appearance, val scope: CoroutineScope,
          val profiles: Profiles = Profiles(context)) {
    val images = Images(context.applicationContext, scope)
    val visits: Visits = Visits(scope, { playback.silence() }) { it.close(this) }
    val bars = Bars()
    val playback: Playback = Playback(context.applicationContext, scope, images::bytes, { front && focused && !away && linked == null && !busy && !connecting }) { (visits.top as? ViewerScreen)?.plays == true }
    var live by mutableStateOf<Live?>(null)
    /** How often the reader came back to the applet. A list that failed while they were away tries again once. */
    var returns by mutableIntStateOf(0)
    /** Lets go of a post that is recorded as a picture. The page being covered does that at once, also while nothing is drawn. */
    var recording: (() -> Unit)? = null
    val exports = Exports(this)
    /** Pictures uncovered in the current session. */
    val bare = mutableStateMapOf<String, Unit>()
    /** The session ended. Only a new Activity can open another. */
    var ended by mutableStateOf(false)
    /** How wide a page is drawn, for what moves along with it. */
    var pageWidth = 0f
    var sheet by mutableStateOf<Sheet?>(null)
        private set
    /** The communities at the side of Home are open. */
    var drawer
        get() = aside
        set(on) { if (on) playback.silence(); aside = on }
    private var aside by mutableStateOf(false)
    var question by mutableStateOf<Question?>(null)
        private set
    var incoming by mutableStateOf<String?>(null)
    var alert by mutableStateOf<String?>(null)
    var toast by mutableStateOf<Toast?>(null)
        private set
    /** The website layer is over the applet. */
    var away by mutableStateOf(false)
    /** Outside pages do not emit the signed-in website signals. The attached panel owns their actions. */
    internal var linked by mutableStateOf<ArticlePanel?>(null)
    /** The applet itself is in front. */
    var front by mutableStateOf(true)
    /** How often the applet left the screen. What was asked for before that doesn't go on after it. */
    @Volatile var stops = 0
        private set
    /** The applet leaves the screen. */
    fun stopped() {
        front = false
        stops++
        exports.stop()
        live?.offline?.stop()
        playback.stop()
        live?.account?.let { if (it.phase == Phase.READY) it.cover() }
    }
    /** The applet's window takes the touches. It doesn't while the notifications are open or another window is over it. */
    var focused by mutableStateOf(true)
    /** Reddit itself is being opened. */
    var opening by mutableStateOf(false)
        private set
    lateinit var palette: Palette

    init { appearance.waits = { scope.launch { mend() } } }

    /** An appearance setting was changed while their file is damaged. The file is only touched once the account is chosen. */
    private suspend fun mend() = tell(when {
        profiles.choosing -> "This change lasts until you close the app. Change it again after you choose an account to keep it."
        else -> when (appearance.mend(context.applicationContext)) {
            Appearance.Mended.SAVED -> "Your change was saved. A copy of the damaged settings file was kept."
            Appearance.Mended.NOT_COPIED -> "The damaged settings file couldn’t be copied, so it stays as it is. Your change lasts only until you close the app."
            Appearance.Mended.NOT_SAVED -> "A copy of the damaged settings file was kept, but your change couldn’t be saved. It lasts until you close the app. Change it again to try once more."
        }
    })

    fun begin(session: Session, mountAction: suspend () -> Unit): Live {
        val live = Live(this, session, scope, mountAction)
        this.live = live
        if (profiles.wasUnsent()) tell("Your last vote here was not sent, because you changed the account.")
        if (profiles.wasUnconfirmed()) tell("The previous sign-in may need to be renewed.")
        scope.launch {
            snapshotFlow { listOf(live.account.phase, live.account.ownerScope, live.account.signedOut, live.account.open) }.collect { (phase, _, out, open) ->
                if (this@App.live !== live) return@collect
                bars.show()
                // Only a page that offers to sign in says so. One that is still being drawn says nothing.
                if (phase == Phase.SIGN_IN && out == true) { profiles.lapse(); profiles.left() }
                // A sign-in that was asked for goes to Reddit's page as soon as there is one.
                if ((phase == Phase.SIGN_IN || open == true && phase != Phase.READY && phase != Phase.GUEST) && profiles.attempt?.shown == false) signIn()
                if (phase == Phase.READY) {
                    (profiles.joined() ?: profiles.left())?.let { from ->
                        tell("Now using u/" + live.account.self?.name.orEmpty(), "Undo") { profiles.select(this@App, from) }
                    }
                    if (rest?.isActive != true) rest = scope.launch { follow(live) }
                    try { withTimeoutOrNull(3_000) { live.session.flushProfile() } } catch (_: ClientFailure) { }
                }
            }
        }
        // The switcher shows an account as it was when it was last proven here.
        scope.launch {
            snapshotFlow { Triple(live.account.self.takeIf { live.account.phase == Phase.READY && !live.account.covered }, live.mine.picture, live.mine.karma) }.collect { (self, picture, karma) ->
                if (this@App.live !== live) return@collect
                profiles.known = self != null
                val old = self?.let { profiles.face(profiles.current) }?.takeIf { it.name == self.name }
                if (self != null) profiles.keep(Face(self.name, picture.ifEmpty { old?.icon.orEmpty() }, if (karma >= 0) karma else old?.karma ?: -1))
            }
        }
        return live
    }

    /** What [follow] does for the person who is here. It ends with them. */
    private var rest: Job? = null

    /**
     * Everything the first posts can do without. The second page alone loads all of Reddit's home once more, so together it
     * would hold them up. They are not waited for longer than ten seconds, since the reader may have opened something else.
     */
    private suspend fun follow(live: Live) {
        val owner = live.account.self?.id ?: return
        fun still() = this.live === live && live.account.phase == Phase.READY && live.account.self?.id == owner
        // A write from before that never got an answer is looked up at once. One made on the second page needs that page.
        val left = live.journal.left(owner)
        if (!still()) return
        if (left?.none { it.identity.context == ACTION } != true) live.actionPage.start()
        live.actions.recover()
        withTimeoutOrNull(10_000) { snapshotFlow { live.fed }.first { it } }
        if (!still()) return
        live.actionPage.start()
        live.mine.start()
        live.inbox.look()
        live.recents.start()
    }

    fun open(screen: Screen) {
        linked?.let { it.leave { open(screen) }; return }
        drawer = false
        if (visits.top.key == screen.key) { sheet = null; return }
        sheet = null
        bars.show()
        visits.push(screen)
    }

    /** Puts [screen] in the place of the one on top. */
    fun replace(screen: Screen) {
        sheet = null
        bars.show()
        visits.swap(screen)
    }

    fun choose(tab: Tab) {
        when {
            tab.make == null -> member("post") { open(ComposeScreen(visits.stack.filterIsInstance<CommunityScreen>().lastOrNull()?.name.orEmpty())) }
            tab != visits.tab -> { drawer = false; bars.show(); playback.stop(); visits.select(tab); if (tab == Tab.INBOX) live?.inbox?.look() }
            visits.stack.size > 1 -> { bars.show(); visits.reset() }
            else -> scope.launch { bars.show(); visits.top.top(this@App) }
        }
    }

    /** How many sheets, questions and drawers are drawn, with the ones that are still on their way out. */
    var layers by mutableIntStateOf(0)
    /** A sheet, a question or the drawer stands over the pages, or has not quite left. */
    val raised get() = sheet != null || question != null || drawer || layers > 0
    /** Something stands over the pages and the bars, so nothing in them can be used. */
    val busy get() = raised || opening || profiles.switching || unproven
    /** A layer or a page is on its way out. */
    val passing get() = visits.passing || layers > listOf(sheet != null, question != null, drawer).count { it }
    /** Somebody can see [page] and use it: it is in front, nothing covers it, and the applet itself is in front. */
    fun shows(page: Screen) = visits.ready(page) && !busy && !connecting && front && !away && linked == null

    /** Who could see the pages when a Back gesture began, or null without a gesture. */
    private var began: Any? = null
    private fun seer(): Any = if (unproven) false else live?.account?.run { losses to self?.id } ?: true
    /** A finger starts to go back. */
    fun starting() { began = seer() }
    /** The gesture is over. False when the cover came or went meanwhile: it was meant for a page that is not the one in sight now. */
    fun counts(): Boolean = (began == null || began == seer()).also { began = null }

    /**
     * Back closes the nearest layer first. False when nothing is left to close, and then the applet itself is left. That is
     * also all it does while the owner is not proven: a page, a sheet or an editor that nobody can see is not touched.
     */
    fun back(): Boolean = when {
        profiles.switching -> true
        unproven -> false
        // One movement is one Back. Another one meanwhile would close something that nobody has seen yet.
        passing -> true
        question != null -> { question = null; true }
        sheet != null -> { sheet = null; true }
        drawer -> { drawer = false; true }
        // No page is in front until somebody reads, so Back ends the sign-in that was started here.
        cancels && live?.account?.phase != Phase.GUEST -> { profiles.abandon(this); true }
        visits.top.back(this) || leave() -> true
        cancels -> { profiles.abandon(this); true }
        else -> false
    }

    /** A sign-in was started in this account and has not ended, so there is a way back to the one before. */
    val cancels get() = profiles.attempt != null && live?.account?.phase != Phase.READY

    /** How far a sheet follows the finger of a Back gesture. */
    val lean = Animatable(0f)
    /** Nothing is left for Back to close, so the system may show what is behind the applet. */
    val bottom get() = !raised && !passing && !profiles.switching && !cancels && visits.tab == Tab.HOME && visits.stack.size == 1

    /** Shows what Back would leave behind while the finger still moves. */
    fun peek(progress: Float) {
        if (question != null || unproven || passing || began != null && began != seer()) return
        if (sheet != null || drawer) scope.launch { lean.snapTo(progress) } else if (!visits.top.steady) visits.peek(progress)
    }

    /** The page is covered until Reddit says who is signed in. What a finger had half done then is let go, and nothing new starts. */
    val unproven get() = live?.account?.let { it.covered || it.self != null && it.phase != Phase.READY } == true

    /** The finger went back, or Back did something else than leave the page. */
    fun settle() { scope.launch { lean.animateTo(0f, Motion.settle()) }; visits.settle() }

    /** Leaves the page, whatever is open inside it. */
    fun leave(): Boolean {
        val moved = visits.pop()
        if (moved) bars.show()
        else if (visits.tab != Tab.HOME) { bars.show(); visits.select(Tab.HOME); return true }
        return moved
    }

    /** A sheet, a question or the drawer covers the button for the sound, so each ends the sound before it opens. */
    fun show(long: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
        playback.silence()
        val next = Sheet(long, content)
        val panel = linked
        if (panel != null) panel.menu = next else sheet = next
    }
    fun hide() { linked?.menu = null; sheet = null }
    fun ask(title: String, text: String, yes: String, no: String = "Cancel", danger: Boolean = false, not: () -> Unit = {}, run: () -> Unit) {
        linked?.let { it.leave { ask(title, text, yes, no, danger, not, run) }; return }
        playback.silence()
        sheet = null
        question = Question(title, text, yes, no, danger, not, run = run)
    }
    /** Asks for a few words in [form] before [run]. */
    fun fill(title: String, yes: String, can: () -> Boolean, form: @Composable () -> Unit, run: () -> Unit) { playback.silence(); sheet = null; question = Question(title, "", yes, can = can, form = form, run = run) }
    fun answered() { question = null }

    fun tell(text: String, action: String? = null, glyph: Glyph? = null, run: () -> Unit = {}) { toast = Toast(text, action, glyph, run) }
    /** Changes the list [key] that this phone keeps, and goes on with [done] once that is saved. Otherwise it says why nothing changed. */
    fun keep(live: Live, key: String, next: (List<String>) -> List<String>, done: () -> Unit = {}) {
        val owner = live.account.ownerScope
        live.scope.launch {
            val saved = live.data.change(key, next)
            if (live.account.ownerScope != owner) return@launch
            if (saved) done() else tell(if (live.data.lists(key) == null) "This list couldn’t be read, so nothing was changed" else "Couldn’t save that on this phone. Nothing was changed")
        }
    }
    fun quiet(which: Toast) { if (toast === which) toast = null }

    /** Runs [act] for somebody who is signed in. Anybody else is offered to sign in first. */
    fun member(word: String, act: () -> Unit) {
        val phase = live?.account?.phase
        if (phase == Phase.READY) act()
        // Too early to say whether anyone is signed in.
        else if (phase != null && phase != Phase.STARTING) show { SignInSheet(this@App, word) }
    }

    /** Reveal the exact page the guest was reading, including any posts loaded since the first batch. */
    fun reveal(path: String, title: String) {
        val account = live?.account ?: return
        val reading = path == Site.POPULAR && account.phase == Phase.GUEST && account.onPopular &&
            account.connection.value == ReaderState.CONNECTED
        visitSite(if (reading) MAIN else ACTION, path, title, reading)
    }

    fun signIn() = visitSite(MAIN, "/login/", when (profiles.attempt?.made) { true -> "Add an account"; false -> "Sign in again"; null -> "Sign in to Reddit" },
        detail = if (profiles.attempt?.made == true) "This opens a separate session. Your other accounts stay signed in." else "")

    fun signOut() {
        val name = live?.account?.self?.name ?: return
        ask("Sign out of u/$name?", "Reddit opens. Tap your picture there, then Log Out." + if (profiles.ready.size > 1) " Your other accounts stay signed in." else "", "Open Reddit", danger = true) { reveal("/", "Sign out") }
    }

    private fun visitSite(page: String, path: String, title: String, current: Boolean = false, detail: String = "") {
        val live = live ?: return
        linked?.let { it.leave { visitSite(page, path, title, current, detail) }; return }
        if (opening || away) return
        sheet = null
        playback.stop()
        opening = true
        scope.launch {
            try {
                if (!profiles.expose()) { tell("Couldn’t save the account choice."); return@launch }
                val route = path.removePrefix(Site.ORIGIN).ifEmpty { "/" }
                val source = visits.top
                suspend fun show(): Boolean {
                    if (this@App.live !== live || away || !front || visits.top !== source) return false
                    val firstHome = page == ACTION && route == "/" && !live.actionPage.isCompleted
                    if (page == ACTION) {
                        live.desk.left()
                        if (!live.actionPage.await()) return false
                    }
                    if (!current && !firstHome && !live.session.loadPath(page, route)) return false
                    if (this@App.live !== live || away || !front || visits.top !== source) return false
                    return live.session.showWebsite(page,
                        WebsiteSheet(title, detail, color = palette.page.argb(), accent = palette.accent.argb()))
                }
                val shown = withTimeoutOrNull(10_000) {
                    if (page == ACTION) live.desk.lane.withLock(BrowserLane.Priority.INTERACTION) { show() }
                    else show()
                }
                if (shown != true) visitFailed()
            } catch (_: ClientFailure) { visitFailed() }
            finally { opening = false }
        }
    }

    private fun visitFailed() {
        tell("Couldn’t open Reddit. Check your connection or browser.", "Settings") {
            computer.nirvana.moksha.runtime.MokshaSettings.show(context)
        }
    }

    /** The reader closed Reddit. They may have changed the account there, which only Reddit can say. */
    fun returned(page: String) {
        val live = live ?: return
        live.account.returned()
        when (live.account.phase) {
            Phase.READY -> scope.launch { if (live.account.prove()) { live.mine.stale(); live.inbox.look(); live.marks.returned() } }
            Phase.GUEST -> if (live.account.guestReturned(page == MAIN)) returns++
            else -> live.account.reconnect()
        }
    }

    suspend fun closeWebsite() { if (away || linked != null) runCatching { live?.session?.showWebsite(MAIN, false) } }

    fun share(path: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, if (path.startsWith("http")) path else Site.ORIGIN + path)
        context.startActivity(Intent.createChooser(send, null))
    }

    fun copy(text: String, word: String) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Reddit", text))
        if (android.os.Build.VERSION.SDK_INT < 33) tell("$word copied")
    }

    /** Another person, or nobody, is signed in. Nothing of the last one stays. */
    fun forget() {
        exports.stop()
        recording?.invoke()
        rest?.cancel()
        live?.fed = false
        live?.actions?.stop()
        live?.offline?.forget()
        live?.marks?.clear()
        live?.mine?.clear()
        live?.inbox?.clear()
        live?.alerts?.dismiss()
        live?.desk?.left()
        images.trim()
        playback.stop()
        sheet = null
        question = null
        toast = null
        bare.clear()
        drawer = false
        visits.clear()
    }

    fun end() {
        forget()
        live = null
        away = false
        ended = true
        playback.stop()
    }
}

/** The five places in the bottom bar. The one without [make] opens over the page the reader is on. */
enum class Tab(val label: String, val line: Glyph, val fill: Glyph, val make: (() -> Screen)?) {
    HOME("Home", Icons.Home, Icons.HomeFill, { HomeScreen() }),
    DISCOVER("Explore", Icons.Explore, Icons.ExploreFill, { DiscoverScreen() }),
    CREATE("Create", Icons.Plus, Icons.Plus, null),
    INBOX("Inbox", Icons.Bell, Icons.BellFill, { InboxScreen() }),
    ME("You", Icons.Person, Icons.PersonFill, { MeScreen() })
}

/**
 * Each tab's own pages. The page under the top one stays composed, so Back has nothing to build. A page that is taken away
 * is told through [close]. Before any other page comes to the front [turning] is called, while the old one is still there.
 */
@Stable
class Visits(private val scope: CoroutineScope, private val turning: () -> Unit, private val close: (Screen) -> Unit) {
    var tab by mutableStateOf(Tab.HOME)
        private set
    private val stacks = Tab.entries.associateWith { tab -> mutableStateListOf<Screen>().apply { tab.make?.let { add(it()) } } }
    val stack get() = stacks.getValue(tab)
    /** Every page that is open, in any tab. */
    val all get() = stacks.values.flatten()
    val top get() = stack.last()
    /** The page sliding away after Back. */
    var leaving by mutableStateOf<Screen?>(null)
        private set
    /** How far the top page, or the one that is leaving, covers the one below. */
    val cover = Part()
    private var motion: Job? = null
    private var peeking = false
    /** The tabs that were open since the start, or since somebody else came. */
    private var met by mutableStateOf(setOf(Tab.HOME))

    /** How far the page of a newly chosen tab has come in, and from which side. */
    val entry = Part()
    var way = 1
        private set
    /** The page of the tab before. It fades out while the new one comes in. */
    var past by mutableStateOf<Screen?>(null)
        private set
    private var turn: Job? = null

    /** A share from 0 to 1. Unlike an Animatable it takes a new value at once, also in the middle of a movement that was just stopped. */
    class Part {
        var value by mutableFloatStateOf(1f)
        suspend fun to(end: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>) =
            androidx.compose.animation.core.animate(value, end, animationSpec = spec) { now, _ -> value = now }
    }

    /** Where a page was drawn: how far aside and down in pixels, how solid, and how far it had come. */
    class Place(val x: Float, val y: Float, val alpha: Float, val cover: Float)
    /** Each page writes down where it was drawn last. */
    val drawn = HashMap<Screen, Place>()
    /**
     * When one movement takes over from another, the places all pages had at that moment, from the lowest page up. Each page then moves
     * from there to its new place over the length of [blend], so nothing jumps. A page that has no new place stays and fades.
     */
    var held by mutableStateOf<Map<Screen, Place>>(emptyMap(), referentialEqualityPolicy())
        private set
    val blend = Part()

    /** All pages that are drawn, from the lowest up. The page below the top one stays composed, so Back shows it at once. */
    val pages: List<Screen> get() {
        val list = ArrayList<Screen>()
        past?.let { list += it }
        list += stack.takeLast(if (leaving == null) 2 else 1)
        leaving?.let { list += it }
        // The ones that only fade keep their place among the others, below the page on top.
        var below = -1
        for (page in held.keys) {
            val at = list.indexOf(page)
            if (at >= 0) below = at
            else { below = (below + 1).coerceAtMost(list.lastIndex); list.add(below, page) }
        }
        return list
    }

    /**
     * The pages the other tabs would show. They stay composed out of sight, so a tab that was open before comes back as it was
     * with nothing to build. Only pages with the bottom bar are kept, because only from those can the reader change the tab.
     */
    val resting: List<Screen> get() {
        val shown = pages
        return met.filter { it != tab }.flatMap { stacks.getValue(it).takeLast(2) }.filter { !it.bare && it !in shown }
    }

    /** Pages are on their way. */
    val moving get() = leaving != null || past != null || cover.value != 1f || entry.value != 1f || held.isNotEmpty()
    /** Something is on its way out. */
    val passing get() = leaving != null || past != null

    /** The one page that can be used, from the moment most of it shows. While pages change places there is never a second one. */
    fun ready(page: Screen) = page === top && entry.value >= HALF && if (leaving == null) cover.value >= HALF else cover.value < HALF

    /** How far [page] has come, from 0 to 1, for what moves inside it. */
    fun come(page: Screen): Float {
        if (page === (leaving ?: top)) return cover.value
        val from = held[page]?.cover ?: return 1f
        return if (page === top || page in stack) from + (1f - from) * blend.value else from
    }

    /** Notes where every page is now, for a movement that takes over. */
    private fun hold() {
        val now = pages
        drawn.keys.retainAll(now.toSet())
        held = LinkedHashMap<Screen, Place>().apply { for (page in now) drawn[page]?.let { put(page, it) } }
    }

    /** Runs a movement to its end, together with the way there from the places in [held]. */
    private suspend fun go(what: Part, to: Float, spec: androidx.compose.animation.core.AnimationSpec<Float>) {
        val from = held
        coroutineScope {
            if (from.isNotEmpty()) launch { blend.to(1f, spec) }
            what.to(to, spec)
        }
        if (held === from) held = emptyMap()
    }

    /** Waits for the frame that builds a new page. A movement that starts together with it would lose its first part to that long frame. */
    private suspend fun built() { androidx.compose.runtime.withFrameNanos { } }

    /** Waits until no page moves, so what arrives meanwhile is not built in the middle of a movement. It never waits for long. */
    suspend fun rest() { withTimeoutOrNull(600) { snapshotFlow { !moving }.first { it } } }

    fun push(screen: Screen) {
        turning()
        motion?.cancel()
        peeking = false
        if (leaving != null || cover.value != 1f || held.isNotEmpty()) hold()
        leaving = null
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (still()) { held = emptyMap(); cover.value = 1f; stack.add(screen); return@launch }
            blend.value = 0f
            cover.value = 0f
            stack.add(screen)
            built()
            go(cover, 1f, if (screen.rises) Motion.rise() else Motion.page())
        }
    }

    /** Puts [screen] in the place of the top page. When that one is moving, the new one goes on with its movement. */
    fun swap(screen: Screen) {
        turning()
        settle()
        stack.add(screen)
        if (stack.size > 2) close(stack.removeAt(stack.lastIndex - 1))
    }

    fun pop(): Boolean {
        if (stack.size < 2) return false
        turning()
        motion?.cancel()
        val led = peeking
        peeking = false
        // The page goes back from where it is, so only what an earlier movement left behind has to be held.
        val other = leaving != null
        if (other || held.isNotEmpty()) hold()
        leaving = stack.removeAt(stack.lastIndex).also(close)
        motion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (still()) { held = emptyMap(); leaving = null; cover.value = 1f; return@launch }
            blend.value = 0f
            // Another page was leaving above this one, which has not moved yet.
            if (other) cover.value = 1f
            built()
            // A page that a finger already moved goes on from there at once.
            go(cover, 0f, if (led) Motion.settle() else if (leaving?.rises == true) Motion.fall() else Motion.pageAway())
            leaving = null
            cover.value = 1f
        }
        return true
    }

    /** Moves the top page a little aside, so the one below can be seen. */
    fun peek(progress: Float) {
        if (stack.size < 2 || passing) return
        // A page that is still coming in is not pulled ahead by the finger.
        if (!peeking && cover.value != 1f) return
        if (progress > 0f) turning()
        peeking = true
        motion?.cancel()
        cover.value = 1f - progress * .35f
    }

    fun settle() {
        if (!peeking) return
        peeking = false
        motion?.cancel()
        motion = scope.launch { cover.to(1f, Motion.settle()) }
    }

    fun reset() {
        turning()
        while (stack.size > 2) close(stack.removeAt(1))
        pop()
    }

    /** Goes to another tab. During a change every page goes on from where it is, also back to the tab that still fades out. */
    fun select(next: Tab) {
        turning()
        motion?.cancel()
        turn?.cancel()
        peeking = false
        if (moving) hold()
        leaving = null
        val old = top
        way = if (next > tab) 1 else -1
        turn = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            cover.value = 1f
            tab = next
            met += next
            if (still()) { past = null; held = emptyMap(); entry.value = 1f; return@launch }
            blend.value = 0f
            entry.value = 0f
            past = old
            built()
            go(entry, 1f, Motion.tab())
            past = null
        }
    }

    fun clear() {
        turning()
        motion?.cancel()
        turn?.cancel()
        peeking = false
        held = emptyMap()
        drawn.clear()
        leaving = null
        past = null
        tab = Tab.HOME
        met = setOf(Tab.HOME)
        for ((tab, stack) in stacks) { stack.forEach(close); stack.clear(); tab.make?.let { stack.add(it()) } }
        cover.value = 1f
        entry.value = 1f
    }
}
