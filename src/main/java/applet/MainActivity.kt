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
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import computer.nirvana.moksha.client.SessionSignal
import computer.nirvana.moksha.runtime.DebugControls
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*

/** Draws the applet, opens its session and passes on what happens to the website and the account. */
class MainActivity : ComponentActivity() {
    private val pace = Pace()
    // Compose's own dispatcher and the phone's animation setting, because the pages animate from here.
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main + pace)
    private lateinit var app: App
    private var requestingFor: String? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val owner = requestingFor
        requestingFor = null
        val live = app.live ?: return@registerForActivityResult
        if (owner != null && live.account.ownerScope == owner && !live.account.covered) {
            live.alerts.enable(granted)
            if (!granted) app.tell("Allow notifications in Android settings to use phone alerts.")
        }
    }

    fun requestAlerts(live: Live) {
        if (live.account.covered || live !== app.live) return
        if (Build.VERSION.SDK_INT >= 33 && !live.alerts.permitted()) {
            requestingFor = live.account.ownerScope ?: return
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else live.alerts.enable(true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) setIntent(intent)
        app.incoming = incomingLink(intent)
        app.alert = intent.getStringExtra(Alerts.OPEN)
    }

    /** Keeps up with whether the phone pays for its data, for as long as this activity lives. */
    private fun watchNetwork(appearance: Appearance) {
        val networks = getSystemService(ConnectivityManager::class.java) ?: return
        appearance.metered = networks.isActiveNetworkMetered
        val watch = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, now: NetworkCapabilities) {
                val metered = !now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                scope.launch { appearance.metered = metered }
            }
        }
        if (runCatching { networks.registerDefaultNetworkCallback(watch) }.isSuccess)
            scope.coroutineContext.job.invokeOnCompletion { runCatching { networks.unregisterNetworkCallback(watch) } }
    }

    private var signals: java.io.Closeable? = null
    private var session: Session? = null
    /** The applet's view fills the window, so nothing shows the window's own background. */
    private var filled = false
        set(value) { field = value; back() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugControls.install(this)
        val appearance = Appearance(getSharedPreferences("appearance", MODE_PRIVATE))
        app = App(this, appearance, scope)
        watchNetwork(appearance)
        pace.follow(applicationContext, scope.coroutineContext.job)
        app.incoming = incomingLink(intent)
        app.alert = intent.getStringExtra(Alerts.OPEN)
        intent.removeExtra(Alerts.OPEN)
        paint(appearance.palette())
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
                val tall = app.visits.top.tall && app.live?.account?.phase in setOf(Phase.READY, Phase.GUEST)
                // Its own opaque background is the only one the graphics chip has to paint.
                SideEffect { setBackgroundColor(palette.ground.argb()) }
                LaunchedEffect(palette, tall) { paint(palette, tall) }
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
            override fun handleOnBackCancelled() = app.settle()
            override fun handleOnBackPressed() { if (!app.back()) moveTaskToBack(true); app.settle() }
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
                app.profiles.inspect()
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
                        react(live, signal)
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

    private fun react(live: Live, signal: SessionSignal) {
        when (signal) {
            is SessionSignal.Account -> if (!signal.verified && signal.context == MAIN) { app.playback.stop(); live.account.lost() }
            is SessionSignal.Website -> {
                app.away = signal.visible
                if (signal.visible) app.playback.stop()
                live.account.visiting = signal.visible
                if (signal.visible) {
                    if (live.account.phase == Phase.READY) live.account.doubt()
                    else live.account.visitingGuest(signal.context == MAIN)
                } else app.returned(signal.context)
            }
            else -> Unit
        }
    }

    private fun paint(palette: Palette, tall: Boolean = false) {
        app.palette = palette
        val bars = if (palette.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
        (if (tall) SystemBarStyle.dark(0) else bars).let { enableEdgeToEdge(it, it) }
        back()
    }

    private fun back() = window.setBackgroundDrawable(if (filled) null else ColorDrawable(app.palette.ground.argb()))

    override fun onStart() {
        super.onStart()
        app.front = true
        val account = app.live?.account ?: return
        if (account.phase != Phase.READY || account.visiting) return
        app.live?.marks?.check()
        scope.launch { account.prove(); app.returns++ }
        // Pictures the reader just picked are held back until the page with the form is proven again too.
        app.live?.desk?.again()
    }

    override fun onStop() {
        app.front = false
        app.playback.stop()
        app.live?.account?.let { if (it.phase == Phase.READY) it.cover() }
        super.onStop()
    }

    override fun onDestroy() {
        signals?.close()
        scope.cancel()
        session?.close()
        super.onDestroy()
    }
}
