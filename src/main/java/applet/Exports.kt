package applet

import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import java.io.OutputStream
import kotlinx.coroutines.*

/**
 * Keeps pictures and videos in the phone's own photos. Each is for the person who asked for it, under the proof of that
 * moment, and only while the applet stays on the screen. When any of that is gone the work ends, and what it wrote is
 * deleted. No other app sees a file before it is whole.
 *
 * The last step tells Android's photo store to show the file. Once that has been sent it can't be taken back.
 */
class Exports(private val app: App) {
    /** One file on its way. It is [kept] from when the photo store shows it. */
    class Work(val wanted: () -> Boolean) { @Volatile var kept = false }
    /** What is under way, with the words that each shows meanwhile. */
    private val running = LinkedHashMap<Job, String>()
    /** What the person sees about saves, and which of it says how one ended. */
    private var shown: Toast? = null
    private var told = emptyList<Pair<String, Boolean>>()
    /** The files that are being written now, by their number in the photo store. */
    private val open = HashSet<Long>()
    /** Files that could not be deleted yet. */
    private val left = HashSet<Uri>()

    /** Ends all of it, because nobody is proven to be here any more or the applet left the screen. */
    fun stop() {
        if (running.isEmpty()) return
        running.keys.toList().forEach { it.cancel() }
        running.clear()
        // What was under way goes from the screen now, since the work itself may end only after the applet left it.
        say(emptyList())
    }

    /** Adds how saves [ended], with whether each was kept, to what is on the screen about them. What still runs is said last. */
    private fun say(ended: List<Pair<String, Boolean>>) {
        told = (if (app.toast === shown) told else emptyList()).filter { it !in ended } + ended
        shown?.let(app::quiet)
        val more = if (running.isNotEmpty() && told.any { !it.second }) listOf("Another save continues.") else running.values.filter { it.isNotEmpty() }.distinct()
        shown = (told.map { it.first } + more).takeIf { it.isNotEmpty() }?.let { lines ->
            app.tell(lines.dropLast(1).joinToString("") { it.removeSuffix(".") + ". " } + lines.last())
            app.toast
        }
    }

    /** Starts one [work] and says how it ended. [word] is what is kept, "photo" or "video". A [notice] stands until then. */
    fun start(live: Live, word: String, notice: String = "", ended: (Boolean) -> Unit = {}, work: suspend (Work) -> Unit) {
        val account = live.account
        val (stand, owner) = account.stand to account.ownerScope
        val stops = app.stops
        fun here() = app.live === live && app.front && app.stops == stops
        fun same() = here() && stand != null && account.stand == stand
        val mine = Work(::same)
        lateinit var job: Job
        job = app.scope.launch(start = CoroutineStart.LAZY) {
            try { if (same()) work(mine) } catch (_: CancellationException) { } catch (_: Exception) { }
            // This also runs for work that was ended, so nothing below may wait.
            val was = running.remove(job) != null
            val now = same()
            ended(mine.kept && now)
            // Only the person who asked hears that nothing was kept. One guest can't be told from the next, so guests don't.
            val end = when {
                now && mine.kept -> "Saved to your ${word}s" to true
                now -> "The $word couldn’t be saved" to false
                !mine.kept && here() && owner != null && account.ownerScope == owner ->
                    "Your account had to be checked again, so the $word was not saved. Try again." to false
                else -> null
            }
            if (was || end != null) say(listOfNotNull(end))
        }
        running[job] = notice
        if (notice.isNotEmpty()) say(emptyList())
        job.start()
    }

    /** Older phones would need a permission for this, so there it does nothing. */
    suspend fun picture(work: Work, bytes: ByteArray) {
        if (bytes.size <= 4) return
        val type = when (bytes[0]) { 0x89.toByte() -> "image/png"; 'G'.code.toByte() -> "image/gif"; 'R'.code.toByte() -> "image/webp"; else -> "image/jpeg" }
        put(work, PICTURES, type) { out ->
            for (at in bytes.indices step BLOCK) { currentCoroutineContext().ensureActive(); out.write(bytes, at, minOf(BLOCK, bytes.size - at)) }
            true
        }
    }

    suspend fun video(work: Work, url: String) = put(work, VIDEOS, "video/mp4") { app.images.copy(url, it) }

    private suspend fun put(work: Work, place: Place, type: String, write: suspend (OutputStream) -> Boolean) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 29 || !work.wanted()) return@withContext
        val store = app.context.contentResolver
        val file = synchronized(open) {
            store.insert(place.all, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$NAME${System.currentTimeMillis()}")
                put(MediaStore.MediaColumns.MIME_TYPE, type)
                put(MediaStore.MediaColumns.RELATIVE_PATH, place.folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })?.also { open += ContentUris.parseId(it) }
        } ?: return@withContext
        try {
            val whole = store.openOutputStream(file)?.use { write(Held(it, work.wanted)) } == true
            ensureActive()
            if (whole && work.wanted()) work.kept = store.update(file, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1
        } finally {
            synchronized(open) { if (!work.kept) drop(file); open -= ContentUris.parseId(file) }
        }
    }

    /** Deletes [file] and looks whether it is gone. One that isn't is deleted at the next [sweep]. */
    private fun drop(file: Uri) {
        val store = app.context.contentResolver
        val gone = runCatching { store.delete(file, null, null) == 1 }.getOrDefault(false) || runCatching { rows(file).isEmpty() }.getOrDefault(false)
        if (gone) left -= file else left += file
    }

    /** Deletes what an earlier save left unfinished, such as when the phone closed the applet. It only finds files this applet wrote and never showed. */
    suspend fun sweep() = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 29) synchronized(open) {
            left.toList().forEach(::drop)
            for (place in listOf(PICTURES, VIDEOS)) runCatching {
                rows(place.all, "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? AND ${MediaStore.MediaColumns.IS_PENDING}=1 AND ${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf(app.context.packageName, "${place.folder}/", "$NAME%")).filter { it !in open }.forEach { drop(ContentUris.withAppendedId(place.all, it)) }
            }
        }
    }

    /** The numbers of the files in [from], with those that no other app sees yet. */
    private fun rows(from: Uri, which: String? = null, values: Array<String>? = null): List<Long> {
        val store = app.context.contentResolver
        val columns = arrayOf(MediaStore.MediaColumns._ID)
        val found = if (Build.VERSION.SDK_INT >= 30) store.query(from, columns, Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, which)
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, values)
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }, null) else if (Build.VERSION.SDK_INT >= 29) @Suppress("DEPRECATION") store.query(MediaStore.setIncludePending(from), columns, which, values, null) else null
        return checkNotNull(found).use { all -> buildList { while (all.moveToNext()) add(all.getLong(0)) } }
    }

    /** Takes nothing more once the file is not [wanted]. */
    private class Held(private val out: OutputStream, private val wanted: () -> Boolean) : OutputStream() {
        private fun look() { if (!wanted()) throw java.io.IOException("not wanted any more") }
        override fun write(one: Int) { look(); out.write(one) }
        override fun write(from: ByteArray, at: Int, count: Int) { look(); out.write(from, at, count) }
        override fun flush() = out.flush()
    }

    private class Place(val all: Uri, val folder: String)

    private companion object {
        const val NAME = "reddit-"
        const val BLOCK = 64 * 1024
        val PICTURES = Place(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/Reddit")
        val VIDEOS = Place(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Movies/Reddit")
    }
}
