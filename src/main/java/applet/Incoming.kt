package applet

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/** Only applet reading routes can enter from another app. Never dispatch a write or a website command. */
fun incomingLink(intent: Intent): String? {
    if (intent.action != Intent.ACTION_VIEW) return null
    val path = intent.dataString?.let(::readingPath) ?: return null
    return path.takeIf { screenAt(it) != null }
}

@Composable
fun Incoming(app: App, live: Live) {
    val link = app.incoming ?: return
    val phase = live.account.phase
    val available = !app.away && app.front && !live.account.covered && app.sheet == null && app.question == null
    LaunchedEffect(link, available, phase) {
        if (!available || phase !in listOf(Phase.READY, Phase.SIGN_IN, Phase.GUEST)) return@LaunchedEffect
        app.incoming = null
        if (app.context.intent.action == Intent.ACTION_VIEW) app.context.intent.data = null
        if (phase != Phase.SIGN_IN && (app.profiles.order.size == 1 || !app.profiles.asks)) {
            screenAt(link)?.let(app::open)
            return@LaunchedEffect
        }
        app.show {
            SheetTitle("Open Reddit link")
            val label = if (phase == Phase.READY) app.profiles.name(app.profiles.current) else "Guest"
            SheetRow("Continue as $label", Icons.Person) {
                app.hide()
                if (phase == Phase.SIGN_IN) live.account.browse()
                screenAt(link)?.let(app::open)
            }
            for (profile in app.profiles.order) if (profile != app.profiles.current) {
                SheetRow("Switch to " + app.profiles.name(profile), Icons.Person) {
                    app.context.intent.data = android.net.Uri.parse(Site.ORIGIN + link)
                    app.profiles.select(app, profile)
                }
            }
            SheetRow("Cancel", Icons.Close) { app.hide() }
        }
    }
}
