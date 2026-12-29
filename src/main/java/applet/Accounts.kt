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
    SheetTitle("Accounts")
    Choices(app)
    if (app.live != null) SheetRow("Manage accounts", Icons.Settings) { app.open(AccountsScreen()) }
    Label("Each account keeps its own sign-in, drafts and settings inside the Reddit applet.", Modifier.padding(16.dp), 13, colors.quiet)
}

/** The accounts to open, a way to add one, and what is still left of others. */
@Composable
fun Choices(app: App) {
    val profiles = app.profiles
    for (id in profiles.order) {
        val active = id == profiles.current
        ListRow({ if (active) app.hide() else profiles.select(app, id) }, Modifier.semantics { selected = active }, if (active) "Keep using this account" else "Switch to this account",
            lead = { Portrait(profiles, id) }, trail = if (active) ({ Icon(Icons.Check, colors.danger, Modifier.padding(end = 8.dp), 20.dp) }) else null) { Names(profiles, id) }
    }
    AddRow(app)
    Leftovers(app)
}

/** What belongs to no account on the list. None of it can be opened. */
@Composable
private fun Leftovers(app: App) {
    val live = app.live
    for (rest in app.profiles.rests) {
        val mine = live != null && app.profiles.owns(live, rest)
        ListRow(if (mine) ({ finish(app, rest) }) else null, label = if (mine) "Finish removing this account" else null, lead = { Icon(Icons.Warn, colors.quiet, size = 24.dp) }) {
            Label("Removing an account didn’t finish", size = 15, weight = FontWeight.Medium, lines = 2)
            Label(rest.left + if (mine) " It was yours. Tap to finish removing it."
                else " It stays there and can’t be opened. Only the person it belonged to can finish this, after adding their account here again.", Modifier.padding(top = 2.dp), 13, colors.quiet, height = 19f)
        }
    }
    val count = app.profiles.unmatched - app.profiles.rests.size
    if (count > 0) ListRow(null, lead = { Icon(Icons.Warn, colors.quiet, size = 24.dp) }) {
        Label("Saved data we can’t match to an account", size = 15, weight = FontWeight.Medium, lines = 2)
        Label((if (count == 1) "It" else "There are $count sets. They") + " may be from a removed account or a sign-in that didn’t finish. " +
            "Nothing here opens or deletes that data. To use an account that is missing here, add it again.", Modifier.padding(top = 2.dp), 13, colors.quiet, height = 19f)
    }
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
    Leftovers(app)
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
    if (profiles.unfinished(id)) SheetRow("Continue signing in", Icons.Person) { app.signIn() }
    else if (active) SheetRow("Notifications", Icons.Bell, value = if (live?.data?.read("alerts") == "true") "On" else "Off") { app.open(notificationSettings()) }
    else SheetRow("Switch to this account", Icons.Swap) { profiles.select(app, id) }
    if (!profiles.unfinished(id) && (!active || live?.account?.phase != Phase.READY)) SheetRow("Sign in again", Icons.Reload) { if (active) app.signIn() else profiles.join(app, id) }
    val owner = live?.account?.owner
    val stays = if (active && id != "default" && owner != null) profiles.holds(owner) else null
    if (active && id != "default" && owner != null && stays == null) SheetRow("Remove from this phone", Icons.Leave, colors.danger) { removal(app) }
    else if (active && live?.account?.phase == Phase.READY) SheetRow("Sign out", Icons.Leave, colors.danger) { app.signOut() }
    else if (id != "default") Label("To remove this account from the phone, open it first" + (if (active) " by signing in." else "."), Modifier.padding(16.dp), 13, colors.quiet)
    else if (!active) Label("The first account stays on this phone. Switch to it to sign it out.", Modifier.padding(16.dp), 13, colors.quiet)
    if (stays != null) Label(stays, Modifier.padding(16.dp), 13, colors.quiet, height = 19f)
}

/** Asks the person whose removed account it is before the rest of it goes. The account in use stays signed in. */
private fun finish(app: App, rest: Rest) {
    val owner = app.live?.takeIf { app.profiles.owns(it, rest) }?.account?.owner ?: return
    app.profiles.blocks(rest)?.let { return app.tell(it) }
    val drafts = app.profiles.remains(rest) ?: 0
    app.ask("Finish removing it?", rest.left + " This deletes what is left of the account you removed" + when (drafts) { 0 -> "."; 1 -> ", with 1 draft."; else -> ", with $drafts drafts." } +
        " The one you use now stays signed in.", "Remove", danger = true) {
        if (app.live?.account?.owner == owner) app.profiles.finish(app, owner, rest) else app.tell("Reddit didn’t confirm who is signed in, so nothing was removed.")
    }
}

/** Asks before the account in use leaves this phone. Only its proven owner is asked, and sees how many drafts go with it. */
private fun removal(app: App) {
    val live = app.live ?: return
    val owner = live.account.owner ?: return app.tell("Open this account first, then remove it.")
    if (live.data.shut) return app.reopen()
    val drafts = live.data.drafts().size
    app.ask("Remove ${app.profiles.name(app.profiles.current)}?", "You’ll be signed out here only. Everything saved here for this account is deleted from this phone" + when (drafts) {
        0 -> "."
        1 -> ", with 1 draft."
        else -> ", with $drafts drafts."
    }, "Remove", danger = true) {
        if (live.account.owner == owner) app.profiles.remove(app, owner) else app.tell("Reddit didn’t confirm who is signed in, so nothing was removed.")
    }
}
