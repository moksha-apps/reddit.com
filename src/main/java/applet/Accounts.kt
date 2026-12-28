package applet

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** Every account on this phone, with the one in use marked. */
@Composable
fun Accounts(app: App) {
    val profiles = app.profiles
    SheetTitle("Accounts")
    for (id in profiles.order) {
        val active = id == profiles.current
        if (!active && profiles.unfinished(id)) ListRow(null, lead = { Portrait(profiles, id) }) {
            Names(profiles, id)
            FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp)) {
                Pill("Continue") { profiles.join(app, id) }
                Pill("Remove", quiet = true) { removal(app, id) }
            }
        }
        else ListRow({ if (active) app.hide() else profiles.select(app, id) }, Modifier.semantics { selected = active }, if (active) "Keep using this account" else "Switch to this account",
            lead = { Portrait(profiles, id) }, trail = if (active) ({ Icon(Icons.Check, colors.danger, Modifier.padding(end = 8.dp), 20.dp) }) else null) { Names(profiles, id) }
    }
    AddRow(app)
    if (app.live != null) SheetRow("Manage accounts", Icons.Settings) { app.open(AccountsScreen()) }
    Label("Each account keeps its own sign-in, drafts and settings inside the Reddit applet.", Modifier.padding(16.dp), 13, colors.quiet)
}

/** Starts another account, or goes on with the one that was started. That one can be cancelled for as long as it is not finished. */
@Composable
private fun AddRow(app: App) {
    val open = app.profiles.attempt.takeIf { app.cancels }
    SheetRow(if (open?.made == true) "Finish adding this account" else "Add another account", Icons.Plus) { app.profiles.join(app) }
    if (open != null) SheetRow("Cancel and go back to " + app.profiles.label(open.from), Icons.Swap) { app.profiles.abandon(app) }
}

@Composable
private fun Portrait(profiles: Profiles, id: String) = Avatar(profiles.face(id)?.icon.orEmpty(), 40.dp, name = profiles.face(id)?.name ?: profiles.label(id))

@Composable
private fun Names(profiles: Profiles, id: String, use: Boolean = false) {
    val face = profiles.face(id)
    Label(face?.name ?: profiles.label(id), size = 15, weight = FontWeight.Medium, lines = 1)
    val detail = listOf(if (profiles.unfinished(id)) "Sign-in not finished" else "", if (face != null && face.karma >= 0) short(face.karma) + " karma" else "", if (use) "in use" else "").filter { it.isNotEmpty() }.joinToString(" · ")
    if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 2.dp), 13, colors.quiet, lines = if (largeText) 2 else 1)
}

class AccountsScreen : SettingsPage("Manage accounts", "", { app, _ ->
    val profiles = app.profiles
    Eyebrow("On this phone")
    Order(app)
    AddRow(app)
    if (profiles.pending) Banner("Some browser data still needs removal. Reopen the applet to finish.", glyph = Icons.Warn)
    Eyebrow("When you switch")
    Toggle("Ask which account opens links", on = profiles.asks) { profiles.ask(it) }
    Label("The applet looks for new activity only in the account that is open.", Modifier.padding(16.dp), 13, colors.quiet)
})

/** The accounts in the reader's own order. The handle lifts one, and the others make room for it. */
@Composable
private fun Order(app: App) {
    val profiles = app.profiles
    val touch = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val high = (32 + (if (largeText) 52 else 34) * LocalDensity.current.fontScale).dp
    val step = with(LocalDensity.current) { high.toPx() }
    Box(Modifier.fillMaxWidth().height(high * profiles.order.size)) {
        profiles.order.forEachIndexed { index, id ->
            key(id) {
                val at = remember { Animatable(index * step) }
                var held by remember { mutableStateOf(false) }
                LaunchedEffect(index, step, held) { if (!held) at.animateTo(index * step, Motion.settle()) }
                val count = profiles.order.size
                Box(Modifier.zIndex(if (held) 1f else 0f).height(high).graphicsLayer { translationY = at.value }) {
                    ListRow(null, Modifier.fillMaxHeight(), lead = { Portrait(profiles, id) }, trail = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (count > 1) Box(Modifier.size(48.dp).pointerInput(id, step) {
                                detectDragGestures({ held = true; touch.performHapticFeedback(HapticFeedbackType.LongPress) }, { held = false }, { held = false }) { change, amount ->
                                    change.consume()
                                    val next = (at.value + amount.y).coerceIn(0f, step * (profiles.order.size - 1))
                                    scope.launch { at.snapTo(next) }
                                    profiles.move(id, (next / step).roundToInt() - profiles.order.indexOf(id))
                                }
                            }.semantics {
                                contentDescription = "Move " + profiles.name(id)
                                customActions = listOfNotNull(
                                    CustomAccessibilityAction("Move up") { profiles.move(id, -1); true }.takeIf { index > 0 },
                                    CustomAccessibilityAction("Move down") { profiles.move(id, 1); true }.takeIf { index < count - 1 })
                            }, Alignment.Center) { Icon(Icons.Handle, colors.quiet, size = 21.dp) }
                            Tap(Icons.Dots, "Options for " + profiles.name(id), tint = colors.quiet) { app.show { AccountOptions(app, id) } }
                        }
                    }) { Names(profiles, id, id == profiles.current) }
                }
            }
        }
    }
}

@Composable
fun AccountOptions(app: App, id: String) {
    val profiles = app.profiles
    val live = app.live
    val active = id == profiles.current
    SheetTitle(profiles.name(id))
    if (profiles.unfinished(id)) SheetRow("Continue signing in", Icons.Person) { profiles.join(app, id) }
    else if (active) SheetRow("Notifications", Icons.Bell, value = if (live?.data?.read("alerts") == "true") "On" else "Off") { app.open(notificationSettings()) }
    else SheetRow("Switch to this account", Icons.Swap) { profiles.select(app, id) }
    if (!profiles.unfinished(id) && (!active || live?.account?.phase != Phase.READY)) SheetRow("Sign in again", Icons.Reload) { if (active) app.signIn() else profiles.join(app, id) }
    if (id != "default") SheetRow("Remove from this phone", Icons.Leave, colors.danger) { removal(app, id) }
    else if (active && live?.account?.phase == Phase.READY) SheetRow("Sign out", Icons.Leave, colors.danger) { app.signOut() }
    else if (!active) Label("The first account stays on this phone. Switch to it to sign it out.", Modifier.padding(16.dp), 13, colors.quiet)
}

/** Asks before an account, or a sign-in that was not finished, leaves this phone. */
private fun removal(app: App, id: String) {
    val drafts = app.profiles.drafts(id)
    app.ask("Remove ${app.profiles.name(id)}?", "You’ll be signed out here only." + when (drafts) {
        0 -> ""
        1 -> " 1 draft for this account is deleted from this phone."
        else -> " $drafts drafts for this account are deleted from this phone."
    }, "Remove", danger = true) { app.profiles.remove(app, id) }
}
