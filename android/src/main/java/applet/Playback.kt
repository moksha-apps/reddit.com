package applet

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.Executors

/**
 * Plays one video at a time, muted until the reader turns the sound on. Leaving a video keeps its position.
 * A video goes on without a break when it moves from a list to the viewer and back, because only its surface changes.
 */
@Stable
class Playback(private val context: Context) {
    /** The post whose video has the screen. */
    var current by mutableStateOf("")
        private set
    /** The first frame is drawn, so the still picture can go. */
    var drawn by mutableStateOf(false)
        private set
    var muted by mutableStateOf(true)
        private set
    var paused by mutableStateOf(false)
        private set
    var failed by mutableStateOf("")
        private set
    /** The viewer is open, so no list picks another video. */
    var held by mutableStateOf(false)
    private class Place(val id: String, val view: TextureView, val texture: SurfaceTexture, val surface: Surface, val fit: Boolean)
    private val places = ArrayList<Place>()
    private var player: MediaPlayer? = null
    private var prepared = false
    private val closing = Executors.newSingleThreadExecutor()
    private val positions = HashMap<String, Int>()
    private var size = 0 to 0
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .setOnAudioFocusChangeListener { if (it <= AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) quiet() }.build()

    fun want(id: String) {
        if (id == current) return
        stop()
        current = id
        failed = ""
    }

    fun stop() {
        player?.let { old ->
            if (prepared) runCatching { positions[current] = old.currentPosition }
            // Letting go of a video takes up to 150 ms, which would show as a stop in the scrolling.
            closing.execute { old.release() }
        }
        if (!muted) audio.abandonAudioFocusRequest(focus)
        player = null
        prepared = false
        drawn = false
        paused = false
        current = ""
    }

    fun sound() {
        if (muted) {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            muted = false
            runCatching { player?.setVolume(1f, 1f) }
        } else { quiet(); audio.abandonAudioFocusRequest(focus) }
    }

    private fun quiet() {
        muted = true
        runCatching { player?.setVolume(0f, 0f) }
    }

    fun toggle() {
        val player = player?.takeIf { prepared } ?: return
        runCatching { if (player.isPlaying) player.pause() else player.start(); paused = !player.isPlaying }
    }

    /** Where the video is and how long it is, in milliseconds. */
    fun at(): Pair<Int, Int> = player?.takeIf { prepared }?.let { runCatching { it.currentPosition to it.duration }.getOrNull() } ?: (0 to 0)

    fun seek(to: Int) { player?.takeIf { prepared }?.let { runCatching { it.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST) } } }

    internal fun attach(id: String, url: String, view: TextureView, texture: SurfaceTexture, fit: Boolean, loop: Boolean) {
        val place = Place(id, view, texture, Surface(texture), fit)
        places += place
        if (id != current) return
        player?.let { runCatching { it.setSurface(place.surface) }; fill(view); return }
        if (!playable(url)) return
        val next = MediaPlayer()
        player = next
        runCatching {
            next.setDataSource(context, Uri.parse(url))
            next.setSurface(place.surface)
            next.isLooping = loop
            next.setVolume(if (muted) 0f else 1f, if (muted) 0f else 1f)
            next.setOnVideoSizeChangedListener { _, width, height -> size = width to height; places.forEach { if (it.id == id) fill(it.view) } }
            next.setOnInfoListener { _, what, _ -> if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && player === next) drawn = true; false }
            next.setOnErrorListener { _, _, _ -> if (player === next) { stop(); failed = id }; true }
            next.setOnPreparedListener {
                if (player === next) { prepared = true; positions[id]?.let { next.seekTo(it.toLong(), MediaPlayer.SEEK_CLOSEST) }; next.start() }
            }
            next.prepareAsync()
        }.onFailure { if (player === next) { stop(); failed = id } }
    }

    internal fun detach(texture: SurfaceTexture) {
        val place = places.find { it.texture === texture } ?: return
        val shown = places.lastOrNull { it.id == place.id } === place
        places -= place
        if (place.id == current && shown) {
            val below = places.lastOrNull { it.id == current }
            if (below == null) stop() else { runCatching { player?.setSurface(below.surface) }; fill(below.view) }
        }
        closing.execute { place.surface.release(); texture.release() }
    }

    /** The picture fills its frame like the still picture before it, or shows whole. */
    internal fun fill(view: TextureView) {
        val (width, height) = size
        if (width == 0 || height == 0 || view.width == 0 || view.height == 0) return
        val across = view.width.toFloat() / width
        val down = view.height.toFloat() / height
        val scale = if (places.find { it.view === view }?.fit == true) minOf(across, down) else maxOf(across, down)
        view.setTransform(Matrix().apply { setScale(width * scale / view.width, height * scale / view.height, view.width / 2f, view.height / 2f) })
    }

    companion object {
        fun playable(url: String) = runCatching { java.net.URL(url) }.getOrNull()?.let { it.protocol == "https" && (it.host == "redd.it" || it.host.endsWith(".redd.it")) } == true
    }
}

@Composable
fun Reel(playback: Playback, id: String, url: String, modifier: Modifier, fit: Boolean = false, loop: Boolean = true) = AndroidView({ context ->
    TextureView(context).apply {
        isOpaque = false
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = playback.attach(id, url, this@apply, surface, fit, loop)
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = playback.fill(this@apply)
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { playback.detach(surface); return false }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }
}, modifier)
