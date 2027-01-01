package applet

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.ExpandableLinkPanel
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** The outside page and the Reddit discussion have independent scroll positions and never share a document. */
internal class ArticlePanel(
    private val app: App,
    private val live: Live,
    private val source: Screen,
    private val post: Post,
    private val returnToThread: Boolean,
) : ExpandableLinkPanel, View.OnAttachStateChangeListener {
    private enum class Size { LINE, POST, COMMENTS }
    private val proof = live.account.stand
    private val originalToast = app.toast
    private var height by mutableStateOf(Size.POST)
    private var closing by mutableStateOf(false)
    private val comments = ThreadScreen(post.id, post.sub, start = post, article = true)
    var menu by mutableStateOf<Sheet?>(null)

    override val view = ComposeView(app.context).apply {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        addOnAttachStateChangeListener(this@ArticlePanel)
        setContent {
            val system = LocalDensity.current
            val density = Density(system.density, system.fontScale * app.appearance.textSize.scale)
            Themed(app.appearance.palette()) {
                CompositionLocalProvider(LocalImages provides app.images, LocalDensity provides density) { SourcePost() }
            }
        }
    }

    private fun same() = app.live === live && source === app.visits.top && proof != null && live.account.stand == proof &&
        !live.account.covered && !app.profiles.switching && app.front && !app.ended && !app.away

    fun active() = app.linked === this && !closing && same() && view.isAttachedToWindow

    override fun onViewAttachedToWindow(view: View) {
        app.linked = this
        app.playback.stop()
    }

    override fun onViewDetachedFromWindow(view: View) {
        comments.close(app)
        menu = null
        if (app.linked !== this) return
        app.linked = null
        // openLink announces first display. Only detachment means that the article has actually closed.
        if (returnToThread && !closing && same()) app.scope.launch {
            yield()
            if (same() && app.linked == null) discussion()
        }
    }

    /** Text input and another destination belong to the native page, after the browser has disappeared. */
    fun leave(next: () -> Unit) {
        if (!active()) return
        closing = true
        app.scope.launch {
            val closed = try { live.session.showWebsite(MAIN, false) } catch (_: ClientFailure) { false }
            if (closed && same() && app.linked == null) next()
            else if (app.linked === this@ArticlePanel) closing = false
        }
    }

    fun full(search: Boolean = false) = leave { discussion(search) }

    private fun discussion(search: Boolean = false) {
        val thread = (source as? ThreadScreen)?.takeIf { it.id == post.id }
            ?: ThreadScreen(post.id, post.sub, start = post, commentsFirst = true).also(app::open)
        if (search) thread.searchComments()
    }

    override fun compact(short: Boolean) {
        if (active() && menu == null && height != Size.COMMENTS) height = if (short) Size.LINE else Size.POST
    }

    /** The grip, title and post controls all reveal the same discussion. */
    override fun expand() {
        if (active() && menu == null && height != Size.COMMENTS) height = Size.COMMENTS
    }

    override fun isExpanded() = height == Size.COMMENTS || menu != null

    override fun back(): Boolean {
        if (!active()) return false
        when {
            menu != null -> menu = null
            height == Size.COMMENTS -> height = Size.POST
            else -> return false
        }
        return true
    }

    @Composable
    private fun SourcePost() {
        if (!same()) {
            Label("Return to Reddit to check your account.", Modifier.fillMaxWidth().padding(16.dp), 14, colors.quiet)
            return
        }
        val sheet = menu
        Column(Modifier.fillMaxWidth().background(colors.page).leaves { !active() }) {
            if (sheet != null) {
                Row(Modifier.fillMaxWidth().ruled(), verticalAlignment = Alignment.CenterVertically) {
                    Tap(Icons.Back, "Back to article") { menu = null }
                    Label(post.title, Modifier.weight(1f).padding(end = 16.dp), 14, weight = FontWeight.Bold, lines = 1)
                }
                key(sheet) { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = sheet.draw) }
                return@Column
            }
            val short = height == Size.LINE
            val expanded = height == Size.COMMENTS
            Row(Modifier.fillMaxWidth().pointerInput(Unit) {
                var drag = 0f
                val distance = 24.dp.toPx()
                detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = {
                    if (drag < -distance) expand()
                    if (drag > distance && active() && menu == null) height = if (height == Size.COMMENTS) Size.POST else Size.LINE
                }) { change, dy -> change.consume(); drag += dy }
            }.semantics {
                stateDescription = when {
                    expanded -> "Comments expanded"
                    short -> "Post collapsed"
                    else -> "Post actions"
                }
            }.clickable(role = Role.Button, onClickLabel = when {
                short -> "Show post actions"
                expanded -> "Collapse comments"
                else -> "Show comments"
            }) {
                if (height == Size.POST) expand() else if (active() && menu == null) height = Size.POST
            }
                .heightIn(min = 48.dp).padding(start = 16.dp, end = 14.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Avatar(post.icon, if (short) 26.dp else 34.dp, name = post.sub, square = !post.personal)
                Column(Modifier.weight(1f)) {
                    Label(live.marks.of(post.id).named(post.title), size = 15, weight = FontWeight.Bold, lines = 1)
                    if (!short) Label("${post.subName} · ${ago(post.at)}", size = 13, color = colors.quiet, lines = 1)
                }
                Icon(if (expanded) Icons.Down else Icons.Up, colors.quiet, size = 20.dp)
            }
            if (short) return@Column
            PostBar(app, live, post, reply = ::expand)
            app.toast?.takeIf { it !== originalToast }?.let { note ->
                Banner(note.text, action = note.action.orEmpty()) {
                    if (app.toast === note) { app.quiet(note); note.run() }
                }
            }
            if (expanded) {
                DisposableEffect(comments) { onDispose { comments.close(app) } }
                Box(Modifier.weight(1f)) { comments.Draw(app, live) }
            }
        }
    }
}
