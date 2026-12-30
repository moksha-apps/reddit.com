package applet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import java.io.ByteArrayOutputStream
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Loads pictures from the website's image server, at the size they are drawn. */
class Images(context: Context, private val scope: CoroutineScope) {
    private val memory = object : LruCache<String, ImageBitmap>(32 shl 20) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val loading = HashMap<String, Deferred<ImageBitmap?>>()
    private val fetching = Semaphore(6)
    private val decoding = Semaphore(2)

    // Avoid a process-wide cache shared between profiles. Old downloads are cleared only on request.
    private val legacy by lazy { File(context.cacheDir, "pictures") }
    suspend fun diskBytes() = withContext(Dispatchers.IO) {
        legacy.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
    fun memoryBytes() = memory.size().toLong()
    suspend fun clearPictures(): Boolean {
        trim()
        return withContext(Dispatchers.IO) { !legacy.exists() || legacy.deleteRecursively() }
    }

    fun ready(url: String): ImageBitmap? = memory.get(url)

    suspend fun load(url: String, width: Int): ImageBitmap? {
        memory.get(url)?.let { return it }
        // Rows leave the screen while their pictures arrive. The picture is kept, since the row often comes back.
        val work = loading.getOrPut(url) {
            scope.async {
                try { read(url, width)?.also { memory.put(url, it) } } finally { if (loading[url] === coroutineContext[Job]) loading.remove(url) }
            }
        }
        return work.await()
    }

    /** The file itself, for saving it or for captions. */
    suspend fun bytes(url: String): ByteArray? = if (url.isEmpty()) null else fetch(url).bytes

    /** Writes a large file to [out] as it comes, such as a video that is saved. */
    suspend fun copy(url: String, out: java.io.OutputStream): Boolean = ours(url) && withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 20_000
        try {
            if (connection.responseCode != 200) return@withContext false
            connection.inputStream.use { input ->
                val block = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val n = input.read(block)
                    if (n < 0) break
                    out.write(block, 0, n)
                }
            }
            true
        } catch (_: java.io.IOException) { false } finally { connection.disconnect() }
    }

    fun trim() {
        loading.values.toList().forEach { it.cancel() }
        loading.clear()
        memory.evictAll()
    }

    /** How often the applet came to the screen. */
    var returns by mutableIntStateOf(0)

    private class Holder(val hidden: () -> Boolean, val go: CancellableContinuation<Unit>)
    private val holders = LinkedHashSet<Holder>()

    /** Waits until the phone runs short of memory while the picture is [hidden]. */
    suspend fun short(hidden: () -> Boolean) = suspendCancellableCoroutine { go ->
        val one = Holder(hidden, go)
        holders += one
        go.invokeOnCancellation { holders -= one }
    }

    /**
     * The phone runs short of memory. Pictures that can't be seen go, and load again when the reader comes back to them.
     * Nothing else drops them, because they would have to come over the network again and leave an empty place meanwhile.
     */
    fun scarce() {
        memory.evictAll()
        holders.filter { it.hidden() }.forEach { holders -= it; it.go.resume(Unit) }
    }

    private suspend fun read(url: String, width: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        val bytes = fetching.withPermit { fetch(url).bytes } ?: return@withContext null
        open(bytes, width)
    }

    /** A picture from a file of this phone, [width] pixels wide. */
    suspend fun open(bytes: ByteArray, width: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        decoding.withPermit { runCatching { decode(bytes, width).apply { prepareToDraw() }.asImageBitmap() }.getOrNull() }
    }

    /** What became of a file that was asked for: its [bytes], or why there are none. */
    class Fetched(val end: End, val bytes: ByteArray? = null)
    enum class End { WHOLE, REFUSED, LARGE, SPENT, SLOW, FAILED }
    /** How many bytes several files may still take together. Everything that is read counts, also of a file that is given up. */
    class Budget(@Volatile var left: Long)

    /** Gets a file of at most [most] bytes, and within the [budget] if there is one. Nothing more is asked for or taken once it is not [wanted] any more. */
    suspend fun fetch(url: String, most: Int = LIMIT, budget: Budget? = null, wanted: () -> Boolean = { true }): Fetched = withContext(Dispatchers.IO) {
        if (!ours(url)) return@withContext Fetched(End.REFUSED)
        repeat(2) { attempt ->
            if (attempt > 0) delay(400)
            if (!wanted()) return@withContext Fetched(End.FAILED)
            if (budget != null && budget.left <= 0) return@withContext Fetched(End.SPENT)
            try {
                val got = once(url, most, budget, wanted)
                if (got.end != End.FAILED) return@withContext got
            } catch (_: java.io.IOException) { ensureActive() }
        }
        Fetched(End.FAILED)
    }

    private suspend fun once(url: String, most: Int, budget: Budget?, wanted: () -> Boolean): Fetched = coroutineScope {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 12_000
        // Unpacked bytes would say nothing about how many came over the network.
        if (budget != null) connection.setRequestProperty("Accept-Encoding", "identity")
        // A read that waits for the network ends when the connection is closed, so a cancelled one doesn't go on behind the scenes.
        val guard = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { connection.disconnect() } }
        try {
            val code = connection.responseCode
            val length = connection.contentLengthLong
            when {
                code == 429 -> Fetched(End.SLOW)
                code == 408 || code >= 500 -> Fetched(End.FAILED)
                code != 200 -> Fetched(End.REFUSED)
                length > most -> Fetched(End.LARGE)
                budget != null && length > budget.left -> Fetched(End.SPENT)
                else -> take(connection, length, most, budget, wanted)
            }
        } finally {
            // Closing the stream first could read the rest of the file to keep the connection for later.
            connection.disconnect()
            guard.cancel()
        }
    }

    /** Reads the file of a [connection]. One byte past [most] is enough to know that it is too large. */
    private suspend fun take(connection: HttpURLConnection, length: Long, most: Int, budget: Budget?, wanted: () -> Boolean): Fetched {
        val input = connection.inputStream
        val bytes = ByteArrayOutputStream()
        val block = ByteArray(16 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!wanted()) return Fetched(End.FAILED)
            if (length >= 0 && bytes.size().toLong() == length) break
            // Without a length, a file that ends exactly here can't be told from one that goes on.
            if (budget != null && budget.left <= 0) return Fetched(End.SPENT)
            val n = input.read(block, 0, minOf(block.size.toLong(), most - bytes.size() + 1L, budget?.left ?: Long.MAX_VALUE).toInt())
            if (n < 0) break
            budget?.let { it.left -= n }
            if (bytes.size() + n > most) return Fetched(End.LARGE)
            bytes.write(block, 0, n)
        }
        return Fetched(End.WHOLE, bytes.toByteArray())
    }

    private fun decode(bytes: ByteArray, width: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            val (w, h) = info.size.width to info.size.height
            val scale = scale(w, h, width)
            // On its way to an exact size a picture is first up to twice as wide and high. One that is too large for that only takes a whole step down.
            val step = floor(1 / scale)
            if (w.toDouble() * h / step / step > 2 * PIXELS) decoder.setTargetSampleSize(sample(w, h, ceil(1 / scale).toInt()) { it + 1 })
            else if (scale < 1) decoder.setTargetSize(side(w, scale), side(h, scale))
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val (w, h) = bounds.outWidth to bounds.outHeight
        scale(w, h, width)
        var step = 1
        while (w / (step * 2) >= width) step *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample(w, h, step) { it * 2 } })
    }

    companion object {
        private const val LIMIT = 20 shl 20
        /** The longest side and the most pixels of a drawn picture, and of the file that it is made from. */
        private const val SIDE = 8_192
        private const val PIXELS = 8_000_000L
        private const val FILE_SIDE = 65_535
        private const val FILE_PIXELS = 100_000_000L

        /** How much smaller a picture of [w] by [h] is drawn to be at most [width] wide and to stay within the bounds. A small file can hold a huge picture, so this is settled before any of it is unpacked. */
        internal fun scale(w: Int, h: Int, width: Int): Double {
            require(w in 1..FILE_SIDE && h in 1..FILE_SIDE && w.toLong() * h <= FILE_PIXELS)
            return minOf(1.0, width.toDouble() / w, minOf(SIDE.toDouble() / h, SIDE.toDouble() / w, sqrt(PIXELS.toDouble() / w / h)))
        }

        /** One side of the smaller picture. It is rounded down, so that both sides together stay within the bounds. */
        internal fun side(length: Int, scale: Double): Int = floor(length * scale + 1e-6).toInt().coerceAtLeast(1)

        /** The first sample step from [least] on with which a picture stays within the bounds, however the decoder rounds. */
        internal fun sample(w: Int, h: Int, least: Int, next: (Int) -> Int): Int = generateSequence(least, next).first { step ->
            val (across, down) = (w + step - 1) / step to (h + step - 1) / step
            across <= SIDE && down <= SIDE && across.toLong() * down <= PIXELS
        }

        private val HOSTS = listOf("redd.it", "redditmedia.com", "redditstatic.com")
        /** Pictures come from Reddit's own servers only. */
        fun ours(url: String): Boolean {
            val host = runCatching { URL(url) }.getOrNull()?.takeIf { it.protocol == "https" }?.host ?: return false
            return HOSTS.any { host == it || host.endsWith(".$it") }
        }
    }
}

val LocalImages = staticCompositionLocalOf<Images> { error("No image loader") }

/** Draws a picture, [width] pixels wide. When [url] gives none, the next of [also] is tried. It fills its place and is cut at the edges, or shows whole when it should [fit].
 * Only drawing runs again when it arrives. Until then it shows [before], when a list already loaded that. */
@Composable
fun Picture(url: String, width: Int, modifier: Modifier = Modifier, shape: Shape = RectangleShape, label: String? = null, back: Color = colors.field, before: String = "", fit: Boolean = false, also: List<String> = emptyList(), loaded: (Boolean) -> Unit = {}) {
    val images = LocalImages.current
    val picture = remember(url) { mutableStateOf(images.ready(url) ?: also.firstNotNullOfOrNull(images::ready)) }
    val small = remember(url) { mutableStateOf(if (before.isNotEmpty() && picture.value == null) images.ready(before) else null) }
    val shown = remember(url) { androidx.compose.animation.core.Animatable(if (picture.value == null) 0f else 1f) }
    val seen = LocalSeen.current
    LaunchedEffect(url) {
        if (url.isEmpty()) return@LaunchedEffect
        var dropped = false
        var hid by mutableStateOf(false)
        while (true) {
            if (picture.value == null) {
                if (dropped) snapshotFlow { seen.value }.first { it }
                // From here on a return counts, also one that comes while it still loads.
                val at = images.returns
                hid = false
                for (one in listOf(url) + also.filter { it != url }) if (picture.value == null && one.isNotEmpty()) {
                    snapshotFlow { seen.value }.first { it }
                    picture.value = images.load(one, width)
                }
                loaded(picture.value != null)
                if (picture.value == null) {
                    if (!dropped) return@LaunchedEffect
                    // It was here until the phone ran short of memory. It is asked for once more each time the reader comes back to it.
                    snapshotFlow { hid || images.returns != at }.first { it }
                    continue
                }
                if (seen.value) shown.animateTo(1f, Motion.quick()) else shown.snapTo(1f)
            }
            images.short { !seen.value }
            if (!dropped) launch { snapshotFlow { seen.value }.collect { if (!it) hid = true } }
            dropped = true
            shown.snapTo(0f)
            small.value = null
            picture.value = null
        }
    }
    Canvas(modifier.then(if (label.isNullOrEmpty()) Modifier else Modifier.semantics { contentDescription = label }).clip(shape)) {
        // A picture that hides all of its bed is drawn without one.
        if (!(!fit && shown.value == 1f && picture.value?.asAndroidBitmap()?.hasAlpha() == false)) drawRect(back)
        if (shown.value < 1f) small.value?.let { fill(it, 1f, fit) }
        picture.value?.let { fill(it, shown.value, fit) }
    }
}

internal fun DrawScope.fill(image: ImageBitmap, alpha: Float, fit: Boolean) {
    val (across, down) = size.width / image.width to size.height / image.height
    if (fit) {
        val scale = minOf(across, down)
        val drawn = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt())
        drawImage(image, dstOffset = IntOffset(((size.width - drawn.width) / 2).roundToInt(), ((size.height - drawn.height) / 2).roundToInt()), dstSize = drawn, alpha = alpha, filterQuality = FilterQuality.Medium)
        return
    }
    val scale = maxOf(across, down)
    val seen = IntSize((size.width / scale).roundToInt().coerceAtMost(image.width), (size.height / scale).roundToInt().coerceAtMost(image.height))
    drawImage(image, IntOffset((image.width - seen.width) / 2, (image.height - seen.height) / 2), seen, IntOffset.Zero,
        IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = alpha, filterQuality = FilterQuality.Low)
}
