package applet

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The ways a post can leave the applet. */
@Composable
fun ShareSheet(app: App, live: Live, post: Post) {
    fun act(run: () -> Unit) { app.hide(); run() }
    SheetTitle("Share post")
    SheetRow("Copy link", Icons.Link) { act { app.copy(Site.ORIGIN + post.path, "Link") } }
    if (post.crosspostable) SheetRow("Crosspost to a community", Icons.Cross) { act { app.member("crosspost") { app.open(ComposeScreen("", post)) } } }
    if (Build.VERSION.SDK_INT >= 29) SheetRow("Save as a picture", Icons.Photo) { app.show { PictureOf(app, live, post) } }
    if (!post.personal) SheetRow("Get embed code", Icons.Code) { act { app.copy(embed(post), "Embed code") } }
    SheetRow("Share with another app", Icons.Open) { act { app.share(post.path) } }
}

private fun safe(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** The code Reddit’s own site gives to show a post on another page. */
fun embed(post: Post) = "<blockquote class=\"reddit-embed-bq\"><a href=\"${safe(Site.ORIGIN + post.path)}\">${safe(post.title)}</a><br>by u/${safe(post.author)} in ${safe(post.subName)}</blockquote>" +
    "<script async src=\"https://embed.reddit.com/widgets.js\" charset=\"UTF-8\"></script>"

/** The post as it will look in the photos, before it is kept. */
@Composable
private fun PictureOf(app: App, live: Live, post: Post) {
    SheetTitle("Save as a picture")
    // The recorded post does not outlast the proof of who may read it. After a new proof it is recorded again.
    if (!app.unproven) key(live.account.losses) { Recorded(app, live, post) }
}

@Composable
private fun Recorded(app: App, live: Live, post: Post) {
    val graphics = LocalGraphicsContext.current
    val layer = remember { graphics.createGraphicsLayer() }
    DisposableEffect(layer) {
        val drop = { graphics.releaseGraphicsLayer(layer) }
        app.recording = drop
        onDispose { drop(); if (app.recording === drop) app.recording = null }
    }
    var busy by remember { mutableStateOf(false) }
    val held = live.marks.of(post.id)
    Column(Modifier.padding(16.dp).border(1.dp, colors.edge, colors.box).drawWithContent {
        if (layer.isReleased) return@drawWithContent
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }.background(colors.card).padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(post.icon, 30.dp, Modifier.padding(end = 10.dp), post.sub, square = true)
            Column { Label(post.subName, size = 14, weight = FontWeight.Bold, lines = 1); Label("u/${post.author} · ${ago(post.at)}", size = 13, color = colors.quiet, lines = 1) }
        }
        Label(post.title, size = 18, weight = FontWeight.Bold, lines = 6, height = 24f)
        val warned = held.nsfw != false || held.spoiler != false
        val still = (post.media as? Stills)?.items?.firstOrNull()?.takeUnless { warned }
        if (still != null) Picture(still.url, 1080, Modifier.fillMaxWidth().aspectRatio(still.ratio.takeIf { it > 0f }?.coerceIn(.75f, 2f) ?: 1.5f), label = "", also = still.also)
        else if (!warned && post.text.isNotEmpty()) Label(post.text, size = 15, color = colors.quiet, lines = 8, height = 23f)
        Label(listOfNotNull(if (post.hidden) null else "${short(held.score)} votes", post.comments?.let { counted(it, "comment") }, "reddit.com").joinToString(" · "), size = 13, color = colors.quiet)
    }
    val sheet = remember { app.sheet }
    Pill("Save to your photos", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), wide = true, enabled = !busy) {
        busy = true
        app.exports.start(live, "photo", ended = { kept -> busy = false; if (kept && app.sheet === sheet) app.hide() }) { work ->
            val map = layer.toImageBitmap().asAndroidBitmap()
            val bytes = withContext(Dispatchers.Default) {
                ByteArrayOutputStream().also { out -> map.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, out) }.toByteArray()
            }
            app.exports.picture(work, bytes)
        }
    }
}
