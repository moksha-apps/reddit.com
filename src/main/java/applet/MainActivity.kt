package applet

import android.Manifest
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.DebugControls
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*

/** Draws the applet, opens its session and passes on what happens to the website and the account. */
class MainActivity : ComponentActivity() {
    private val pace = Pace()
    // Compose's own dispatcher and the phone's animation setting, because the pages animate from here.
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main + pace)
    /** Null until what the phone stored has been read. Until then nothing is drawn, opened or answered. */
    private var app: App? = null
    private var requestingFor: String? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val owner = requestingFor
        requestingFor = null
        val app = app ?: return@registerForActivityResult
        val live = app.live ?: return@registerForActivityResult
        if (owner != null && live.account.ownerScope == owner && !live.account.covered) {
            live.alerts.enable(granted)
            if (!granted) app.tell("Allow notifications in Android settings to use phone alerts.")
        }
    }

    fun requestAlerts(live: Live) {
        if (live.account.covered || live !== app?.live) return
        if (Build.VERSION.SDK_INT >= 33 && !live.alerts.permitted()) {
            requestingFor = live.account.ownerScope ?: return
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else live.alerts.enable(true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val app = app
        // Before the start is over, the latest intent is the one it goes by.
        if (app == null || intent.action == Intent.ACTION_VIEW) setIntent(intent)
        if (app == null) return
        app.incoming = incomingLink(intent)
        app.alert = intent.getStringExtra(Alerts.OPEN)
    }

    /** Keeps up with whether the phone pays for its data, for as long as this activity lives. */
    private fun watchNetwork(appearance: Appearance) {
        val networks = getSystemService(ConnectivityManager::class.java) ?: return
        appearance.metered = networks.isActiveNetworkMetered
        appearance.online = networks.activeNetwork != null
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, now: NetworkCapabilities) {
                val metered = !now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                scope.launch { appearance.metered = metered; appearance.online = true }
            }
            override fun onLost(network: Network) { scope.launch { appearance.online = false } }
        }
        if (runCatching { networks.registerDefaultNetworkCallback(watch) }.isSuccess)
            scope.coroutineContext.job.invokeOnCompletion { runCatching { networks.unregisterNetworkCallback(watch) } }
    }

    private var signals: java.io.Closeable? = null
    private var session: Session? = null
    /** The applet's view fills the window, so nothing shows the window's own background. */
    private var filled = false
        set(value) { field = value; this@MainActivity.backdrop() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        pace.follow(applicationContext, scope.coroutineContext.job)
        open()
    }

    private var reading: Job? = null

    /** Reads what the phone stored and starts from it. Without all of it nothing starts, and the page only offers to read it again. */
    private fun open() {
        if (reading?.isActive == true || app != null) return
        val held = hold()
        reading = scope.launch {
            // Files, folders and the check for damage are read here. The main thread only gets the results.
            var note: String? = null
            val stored = try {
                withContext(Dispatchers.IO) { Appearance.read(applicationContext) { note = it } to Profiles(applicationContext).also { it.inspect() } }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            if (stored == null) unread()
            else {
                val app = App(this@MainActivity, stored.first, scope, stored.second)
                begin(app)
                note?.let { app.tell(it) }
            }
            held.close()
        }
    }

    /** Which accounts and settings there are is not known here. So it is not the first start, and nothing may be stored or signed in. */
    private fun unread() = setContentView(ComposeView(this).apply {
        setBackgroundColor(MokshaLight.ground.argb())
        setContent {
            Themed(MokshaLight) {
                Box(Modifier.fillMaxSize().background(colors.ground).systemBarsPadding().verticalScroll(rememberScrollState()), Alignment.Center) {
                    Blank("Your accounts and settings couldn’t be read", "Nothing on this phone was changed. If trying again doesn’t help, close the app and open it once more.",
                        art = Art.PEAK, action = "Try again") { open() }
                }
            }
        }
    })

    /**
     * Keeps the first frame back until this is closed, so the phone goes on showing its start picture and not an empty
     * page in the wrong colour. After half a second the frame comes anyway: a slow disk must not look like a frozen app.
     */
    private fun hold(): java.io.Closeable {
        val view = window.decorView
        val until = SystemClock.uptimeMillis() + 500
        val wait = object : ViewTreeObserver.OnPreDrawListener {
            var over = false
            override fun onPreDraw(): Boolean {
                if (!over && SystemClock.uptimeMillis() < until) return false
                view.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        }
        view.viewTreeObserver.addOnPreDrawListener(wait)
        return java.io.Closeable { wait.over = true }
    }

    /** Draws the applet and opens the session of the account in use. */
    private fun begin(app: App) {
        this.app = app
        val appearance = app.appearance
        app.front = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        app.focused = hasWindowFocus()
        watchNetwork(appearance)
        scope.launch { delay(3_000); app.exports.sweep() }
        app.incoming = incomingLink(intent)
        app.alert = intent.getStringExtra(Alerts.OPEN)
        intent.removeExtra(Alerts.OPEN)
        app.paint(appearance.palette())
        // Two pages live side by side. The one behind, for a comment or for Reddit itself, comes to the front only when it is shown.
        val all = FrameLayout(this)
        val behind = FrameLayout(this).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }
        val root = FrameLayout(this)
        all.addView(behind)
        all.addView(root)
        setContentView(all)
        val screen = ComposeView(this).apply {
            // Opening the session moves this view. Its pages must survive that.
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val palette = appearance.palette()
                val tall = app.visits.top.tall && !app.connecting && !app.unproven && app.live?.account?.phase in setOf(Phase.READY, Phase.GUEST)
                // Its own opaque background is the only one the graphics chip has to paint.
                SideEffect { setBackgroundColor(palette.ground.argb()) }
                LaunchedEffect(palette, tall) { app.paint(palette, tall) }
                val system = LocalDensity.current
                val size = androidx.compose.ui.unit.Density(system.density, system.fontScale * appearance.textSize.scale)
                Themed(palette) {
                    CompositionLocalProvider(LocalImages provides app.images, LocalDensity provides size) { Shell(app, ::recreate) }
                    app.live?.let {
                        it.alerts.Observe()
                        Incoming(app, it)
                    }
                }
            }
        }
        root.addView(screen)
        val back = object : OnBackPressedCallback(true) {
            override fun handleOnBackProgressed(backEvent: BackEventCompat) = app.peek(backEvent.progress)
            override fun handleOnBackStarted(backEvent: BackEventCompat) = app.starting()
            override fun handleOnBackCancelled() { app.counts(); app.settle() }
            override fun handleOnBackPressed() { if (app.counts() && !app.back()) moveTaskToBack(true); app.settle() }
        }
        onBackPressedDispatcher.addCallback(this, back)
        // From Android 12 the system itself moves the applet aside, and it can show the home screen while the finger moves.
        if (Build.VERSION.SDK_INT >= 31) scope.launch { snapshotFlow { app.bottom }.collect { back.isEnabled = !it } }
        // A session that ends takes this view out of the window, so the screen that offers to start again needs it back.
        fun ended() {
            filled = false
            app.end()
            signals?.close()
            signals = null
            (screen.parent as? android.view.ViewGroup)?.removeView(screen)
            root.removeAllViews()
            root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            root.addView(screen)
            root.bringToFront()
        }
        scope.launch {
            try {
                app.profiles.clean()?.let { app.tell("The account is off your list, but removing it didn’t finish. ${it.left}") }
                if (app.profiles.choosing) return@launch
                app.profiles.settle()
                if (app.profiles.choosing) { app.tell("This phone couldn’t store which account is in use. Choose one to try again."); return@launch }
                val opened = Session.open(this@MainActivity, Bindings.CONFIG, Bindings.MODULE, profile = app.profiles.handle)
                session = opened
                root.removeAllViews()
                val live = app.begin(opened) {
                    opened.mount(ACTION, behind, View(this@MainActivity), app.palette.page.argb()) { error ->
                        if (error == "unavailable" || error == "contextReplaced") app.live?.desk?.left()
                    }
                }
                signals = opened.onSignal { signal ->
                    scope.launch signal@{
                        if (app.live !== live) return@signal
                        if (signal is SessionSignal.Website && signal.context == ACTION) {
                            behind.importantForAccessibility = if (signal.visible) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                            root.importantForAccessibility = if (signal.visible) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            (if (signal.visible) behind else root).bringToFront()
                        }
                        app.react(live, signal)
                    }
                }
                opened.mount(MAIN, root, screen, app.palette.ground.argb()) { error ->
                    if (app.live === live && (error == "unavailable" || error == "contextReplaced" ||
                            error == "readerFailed" && live.account.phase == Phase.STARTING)) live.account.unavailable()
                }
                live.account.start()
                filled = true
                opened.failure.collect { if (it != null) ended() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { ended() }
        }
    }

    private fun App.react(live: Live, signal: SessionSignal) {
        when (signal) {
            is SessionSignal.Account -> if (!signal.verified && signal.context == MAIN) { playback.stop(); live.account.lost() }
            is SessionSignal.Website -> {
                away = signal.visible
                if (signal.visible) playback.stop()
                live.account.visiting = signal.visible
                if (signal.visible) {
                    if (live.account.phase == Phase.READY) live.account.doubt()
                    else live.account.visitingGuest(signal.context == MAIN)
                } else returned(signal.context)
            }
            else -> Unit
        }
    }

    private fun App.paint(palette: Palette, tall: Boolean = false) {
        this.palette = palette
        val bars = if (palette.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        (if (tall) SystemBarStyle.dark(0) else bars).let { enableEdgeToEdge(it, it) }
        this@MainActivity.backdrop()
    }

    /** What the window shows wherever the applet's view doesn't: the page colour, or nothing once that view fills it. */
    private fun backdrop() { app?.let { window.setBackgroundDrawable(if (filled) null else ColorDrawable(it.palette.ground.argb())) } }

    override fun onStart() {
        super.onStart()
        val app = app ?: return
        app.front = true
        app.images.returns++
        scope.launch { app.exports.sweep() }
        val account = app.live?.account ?: return
        if (account.phase != Phase.READY || account.visiting) return
        app.live?.marks?.check()
        scope.launch { account.prove(); app.returns++ }
        // Pictures the reader just picked are held back until the page with the form is proven again too.
        app.live?.desk?.again()
    }

    /** The notifications, another window or the way out of the applet takes the touches, long before [onStop]. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        app?.focused = hasFocus
        if (!hasFocus) app?.playback?.silence()
    }

    override fun onPause() {
        app?.playback?.silence()
        super.onPause()
    }

    /** The levels for a phone short of memory. The one between them only says that the applet left the screen. */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level in TRIM_MEMORY_RUNNING_LOW until TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_BACKGROUND) app?.images?.scarce()
    }

    @Deprecated("Deprecated in Android")
    override fun onLowMemory() { super.onLowMemory(); app?.images?.scarce() }

    override fun onStop() {
        app?.stopped()
        super.onStop()
    }

    override fun onDestroy() {
        signals?.close()
        scope.cancel()
        session?.close()
        super.onDestroy()
    }
}
