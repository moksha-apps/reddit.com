package applet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings as AndroidSettings
import android.text.format.DateFormat
import androidx.compose.runtime.*
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.delay

/** A bell check only runs while the app has fresh proof. No message text leaves the inbox. */
class Alerts(private val app: App, private val live: Live) {
    private val manager = app.context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as NotificationManager
    private val data get() = live.data
    private val active get() = app.front && !app.away && live.account.phase == Phase.READY && !live.account.covered
    private val enabled get() = data.read("alerts") == "true"
    private var last = 0

    fun permitted() = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun enable(on: Boolean) {
        if (!active) return
        data.write("alerts", on.toString())
        if (on) update(live.inbox.count) else dismiss()
    }

    fun dismiss() {
        if (last != 0 || data.read("alertTicket") != null) manager.cancel(ID)
        data.write("alertTicket", null)
        last = 0
    }

    private fun time(key: String, fallback: Int) = data.read(key)?.toIntOrNull() ?: fallback
    private val from get() = time("quietStart", 22 * 60)
    private val end get() = time("quietEnd", 7 * 60)
    private fun quiet(): Boolean {
        if (data.read("quiet") != "true") return false
        val minute = LocalTime.now().toSecondOfDay() / 60
        return if (from < end) minute in from until end else minute >= from || minute < end
    }

    fun update(count: Int) {
        if (!active || !enabled || !permitted()) return
        if (count == 0 || quiet() || app.visits.tab == Tab.INBOX) { dismiss(); return }
        if (count == last) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Inbox activity", NotificationManager.IMPORTANCE_DEFAULT))
        val ticket = data.read("alertTicket") ?: UUID.randomUUID().toString()
        data.write("alertTicket", ticket)
        val intent = Intent(app.context, MainActivity::class.java).putExtra(OPEN, ticket)
        val launch = PendingIntent.getActivity(app.context, ticket.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(app.context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle(app.profiles.label(app.profiles.current))
            .setContentText("New activity on Reddit")
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setLocalOnly(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(launch)
            .build()
        try { manager.notify(ID, notice); last = count } catch (_: SecurityException) { enable(false) }
    }

    @Composable
    fun Observe() {
        LaunchedEffect(active, app.alert, live.account.ownerScope) {
            val ticket = app.alert ?: return@LaunchedEffect
            if (!active) return@LaunchedEffect
            app.alert = null
            if (ticket == data.read("alertTicket") && enabled && !live.actions.busy) {
                data.write("alertTicket", null)
                if (app.visits.tab != Tab.INBOX) app.choose(Tab.INBOX)
            }
        }
        LaunchedEffect(active, enabled, live.account.ownerScope) {
            if (active && enabled) while (true) {
                live.inbox.look()
                delay(60_000)
            }
        }
    }

    @Composable
    fun Settings() {
        Head("Phone notifications")
        Toggle("Inbox alerts", "Check for new activity while this app is open. No message previews.", enabled) {
            if (it) (app.context as MainActivity).requestAlerts(live) else enable(false)
        }
        if (!permitted()) Line("Android notification settings", "Notifications are blocked on this phone", glyph = Icons.Bell) {
            val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, app.context.packageName)
            if (runCatching { app.context.startActivity(intent) }.isFailure) app.tell("Open notification settings in Android")
        }
        if (!enabled) return
        val quiet = data.read("quiet") == "true"
        Toggle("Quiet hours", "Pause phone alerts during local hours", quiet) {
            data.write("quiet", it.toString())
            update(live.inbox.count)
        }
        if (quiet) {
            Time("Start", "quietStart", from)
            Time("End", "quietEnd", end)
            if (from == end) Line("Alerts paused all day", open = null)
        }
    }

    @Composable
    private fun Time(title: String, key: String, minutes: Int) {
        Line(title, LocalTime.ofSecondOfDay(minutes * 60L).toString(), glyph = Icons.Clock) {
            val owner = live.account.ownerScope
            TimePickerDialog(app.context, { _, hour, minute ->
                if (active && owner == live.account.ownerScope) {
                    data.write(key, (hour * 60 + minute).toString())
                    update(live.inbox.count)
                }
            }, minutes / 60, minutes % 60, DateFormat.is24HourFormat(app.context)).show()
        }
    }

    companion object {
        const val OPEN = "applet.OPEN_INBOX"
        private const val CHANNEL = "inbox"
        private const val ID = 42
    }
}
