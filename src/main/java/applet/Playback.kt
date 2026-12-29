package applet

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaPlayer.TrackInfo
import android.net.Uri
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Plays one video at a time, muted until the reader turns the sound on. Leaving a video keeps its position.
 * A video goes on without a break when it moves from a list to the viewer and back, because only its surface changes.
 *
 * Some videos come only as a playlist whose parts Android's player can't read. Each quality in it is one whole file, and
 * the sound is another. The picture plays from its file, and the sound joins from its own player once the reader wants it.
 *
 * Every player starts and runs without sound. Only [open] gives one a volume, once that player is seen to run, and only for
 * a [Press] that still [counts].
 * Whatever takes the video from the reader calls [silence], which ends the press, so a video that comes back is quiet until
 * it is pressed again.
 */
@Stable
class Playback(private val context: Context, private val scope: CoroutineScope, private val fetch: suspend (String) -> ByteArray?,
               /** The applet is in front and nothing stands over its page. Only then may a video be heard. */
               private val allowed: () -> Boolean = { true }, private val viewed: () -> Boolean) {
    /** The post whose video has the screen. */
    var current by mutableStateOf("")
        private set
    /** The first frame is drawn, so the still picture can go. */
    var drawn by mutableStateOf(false)
        private set
    /**
     * The reader pressed for the sound of [film]. From the first sound on that holds for one [player] and no other. The sound
     * has to be [heard] before [end], which stays the same when another player takes over. Sound that comes later is a
     * surprise.
     */
    private class Press(val film: String) {
        val end = SystemClock.elapsedRealtime() + PATIENCE
        var player: MediaPlayer? = null
        var heard = false
        val late get() = !heard && SystemClock.elapsedRealtime() >= end
    }
    private var press by mutableStateOf<Press?>(null)
    val muted get() = press == null
    /** What the reader asked for last. It also holds while a video loads: every callback looks here before it starts anything. */
    var paused by mutableStateOf(false)
        private set
    var failed by mutableStateOf("")
        private set
    /** The viewer is the page in front, so no list picks another video. */
    val held get() = viewed()
    /** How the reader likes to watch. It holds for every video until the applet closes. */
    var loops by mutableStateOf(true)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var captions by mutableStateOf(true)
    /** The chosen height of the picture, or 0 for the one that suits the phone. */
    var quality by mutableIntStateOf(0)
        private set
    /** The heights this video comes in. */
    var qualities by mutableStateOf<List<Int>>(emptyList())
        private set
    private class Place(val id: String, val view: TextureView, val texture: SurfaceTexture, val surface: Surface, val fit: Boolean, val video: Video)
    private val places = ArrayList<Place>()
    private var left: Place? = null
    private var player: MediaPlayer? = null
    private var prepared = false
    private var loading: Job? = null
    private var voice: MediaPlayer? = null
    private var spoken = false
    private var sounds = ""
    /** How often a player was sent to another place. */
    private var jumps = 0
    /** Players that wait for more of their file. They can say that they play while nothing comes out. */
    private val starved = HashSet<MediaPlayer>()
    /** The film is on its way to another place, so its picture stands still. */
    private var seeking = false
    /** How often the separate sound was sent to the picture in a row. */
    private var tries = 0
    /** This video turned out to have no sound. */
    var silent by mutableStateOf(false)
        private set
    private val closing = Executors.newSingleThreadExecutor()
    private val positions = HashMap<String, Int>()
    /** Videos whose file failed. The playlist takes over for them. */
    private val refused = HashSet<String>()
    private var size = 0 to 0
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .setOnAudioFocusChangeListener { if (it < 0) silence() }.build()

    /** Plays [id] next. With [rests] it stays paused when the reader had paused it. */
    fun want(id: String, rests: Boolean = false) {
        if (id == current) return
        if (!rests) rested = ""
        if (!stop()) return
        current = id
        paused = rested == id
        failed = ""
    }

    /** A video that was paused when it stopped. */
    private var rested = ""

    /** Lets go of the video. False when it could still be heard, and then it stays here. */
    fun stop(): Boolean {
        if (!silence()) return false
        if (current.isNotEmpty()) rested = if (paused) current else ""
        loading?.cancel()
        loading = null
        sounds = ""
        silent = false
        qualities = emptyList()
        size = 0 to 0
        player?.let { old ->
            if (prepared) runCatching { positions[current] = old.currentPosition }
            // Letting go of a video takes up to 150 ms, which would show as a stop in the scrolling.
            starved -= old
            closing.execute { old.release() }
        }
        free()
        player = null
        prepared = false
        seeking = false
        drawn = false
        paused = false
        current = ""
        return true
    }

    /**
     * The button for the sound of [film]. While anything can be heard it always turns that off. It turns the sound on only
     * where the reader sees the button as [there], and only for the film that is playing.
     */
    fun sound(film: String, there: Boolean) { if (!muted) silence() else if (there && film.isNotEmpty() && film == current) hear(film) }

    /** The reader just pressed for the sound of [film]. Only what handles that press may call this. */
    fun hear(film: String) {
        if (!silence() || !allowed()) return
        val mine = Press(film)
        press = mine
        scope.launch { listen(mine) }
        raise()
    }

    /**
     * Waits until the player that has the sound runs, and gives it its volume then. A player that was started, or says it
     * plays, may still have nothing to give, so its [Course] has to show that it runs. Sound from a file of its own also waits
     * for the picture, which must be drawn and run too. Until then it has no volume, so nothing can sound late, even while
     * this thread is held up. When the press ends is up to [counts] alone.
     */
    private suspend fun listen(press: Press) {
        val heard = Course()
        val seen = Course()
        while (counts(press)) {
            val source = source()?.takeIf(::runs)
            val film = player?.takeIf { sounds.isNotEmpty() && prepared && drawn && runs(it) }
            // Both are looked at every time, since each adds up its own way.
            val sounding = heard.runs(source, place(source), jumps, speed)
            val showing = seen.runs(film, place(film), jumps, speed)
            if (sounding && (showing || sounds.isEmpty())) return open(press, source!!)
            delay(minOf(LOOK, press.end - SystemClock.elapsedRealtime()).coerceAtLeast(1))
        }
    }

    private fun place(of: MediaPlayer?) = of?.let { runCatching { it.currentPosition }.getOrNull() }

    /**
     * How far a player came since the press, added up over many looks. Some phones report the place only every second or so,
     * and a short film starts over between two looks. So one look proves nothing either way, and what counts is the sum.
     */
    private class Course {
        private var from: MediaPlayer? = null
        private var place = -1
        private var time = 0L
        private var jump = 0
        /** The report was seen to change, so from here on its time is known. */
        private var going = false
        private var went = 0
        private var took = 0f
        private val enough get() = went >= ENOUGH && went >= took / 2

        /** Whether [source], now at [at], runs at the pace of the clock. [jumps] counts the times a player was sent elsewhere. */
        fun runs(source: MediaPlayer?, at: Int?, jumps: Int, speed: Float): Boolean {
            // Nothing runs now. What was seen before still counts, but not the time or the way in between.
            if (source == null || at == null) { place = -1; return false }
            if (source !== from) { again(); from = source; place = -1 }
            val now = SystemClock.elapsedRealtime()
            val since = now - time
            val by = at - place
            if (by == 0 && place >= 0 && jump == jumps) { if (since > STALL / minOf(speed, 1f)) again(); return enough }
            val sent = place < 0 || jump != jumps
            place = at
            time = now
            jump = jumps
            // A jump, or a film that starts over, is no way that it came.
            if (sent) going = false
            else if (by < 0 || !going) going = true
            else {
                went += by
                took += since * speed
                if (went > took * 1.5f + AHEAD) again()
            }
            return enough
        }

        private fun again() { going = false; went = 0; took = 0f }
    }

    /** The player that has the sound: the film's own, or the one for its separate sound. */
    private fun source() = if (sounds.isEmpty()) player?.takeIf { prepared } else voice?.takeIf { spoken }

    /** Whether [source] can be giving sound now. */
    private fun runs(source: MediaPlayer) = !paused && source !in starved && runCatching { source.isPlaying }.getOrDefault(false)

    /**
     * Gives [source] its volume. A player may be used only on this thread and each call to it can take long, as can the
     * phone's answer, so the [press] is looked at again after every one.
     */
    private fun open(press: Press, source: MediaPlayer) {
        if (!counts(press)) return
        press.player = player
        val given = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (this.press !== press) { if (this.press?.player == null) audio.abandonAudioFocusRequest(focus); return }
        if (!given) { silence(); return }
        if (!counts(press)) return
        val loud = runCatching { source.setVolume(1f, 1f) }.isSuccess
        if (this.press !== press) { still(source); return }
        if (!loud) silence() else if (counts(press)) press.heard = true
    }

    /** Whether [press] may still bring sound. If it is too late for that, or the video isn't in front, the press ends here. */
    private fun counts(press: Press): Boolean {
        if (this.press !== press) return false
        if (!press.late && allowed()) return true
        silence()
        return false
    }

    /** Gets the sound ready that the reader pressed for. A film with its own needs nothing more than to run. */
    private fun raise() {
        val press = press ?: return
        if (!counts(press)) return
        val film = player?.takeIf { prepared } ?: return
        if (press.film != current || (press.player ?: film) !== film || silent) silence()
        else if (sounds.isNotEmpty() && voice == null) speak()
    }

    /**
     * Neither player can be heard when this returns true, and sound needs another press. The press stays when a player
     * could not be silenced in any way, so the button goes on offering to turn it off.
     */
    fun silence(): Boolean {
        if (!listOfNotNull(player, voice).map(::still).all { it }) return false
        voice?.let { old -> starved -= old; closing.execute { old.release() } }
        voice = null
        spoken = false
        if (press?.player != null) audio.abandonAudioFocusRequest(focus)
        press = null
        return true
    }

    /** Turns [player] down, or stops it when it takes no volume. */
    private fun still(player: MediaPlayer) = runCatching { player.setVolume(0f, 0f) }.isSuccess ||
        runCatching { player.pause() }.isSuccess || runCatching { player.release() }.isSuccess

    /** Starts the sound that has its own file, where the picture is now. */
    private fun speak() {
        val film = player?.takeIf { prepared } ?: return
        if (sounds.isEmpty()) return
        val next = MediaPlayer()
        voice = next
        runCatching {
            next.setVolume(0f, 0f)
            next.setDataSource(context, Uri.parse(sounds))
            next.setOnErrorListener { _, _, _ -> if (voice === next) silence(); true }
            next.setOnInfoListener { _, what, _ -> if (voice === next) told(next, what); false }
            next.setOnSeekCompleteListener { if (voice === next && !paused && player === film) sing(next) }
            next.setOnPreparedListener { if (voice === next) { spoken = true; raise(); match() } }
            next.prepareAsync()
        }.onFailure { silence() }
    }

    /** Whether the picture moves, or will as soon as it can, so that its separate sound may run beside it. */
    private fun moves(film: MediaPlayer) = !paused && !seeking && film !in starved

    /**
     * Runs the [voice], unless it took so long that the reader no longer expects it, or the picture stands still by now.
     * The picture went on while the voice looked for its place. If that took long, the voice looks again, further ahead by
     * as much. It does so a few times at most, since a slow connection would never get there.
     */
    private fun sing(voice: MediaPlayer) {
        val press = press ?: return
        val film = player?.takeIf { prepared } ?: return
        if (!counts(press) || !moves(film)) return
        runCatching {
            val behind = film.currentPosition - voice.currentPosition
            if (kotlin.math.abs(behind) > APART && tries++ < TRIES) { send(voice, film.currentPosition + behind.coerceAtLeast(0)); return }
            voice.start()
            pace(voice)
        }
    }

    /** What a [player] says about itself while it plays. */
    private fun told(player: MediaPlayer, what: Int) {
        when (what) {
            MediaPlayer.MEDIA_INFO_BUFFERING_START -> { starved += player; if (player !== voice) rest() }
            // The voice looks for its place only after the picture waited. Doing so after its own wait would make it wait again.
            MediaPlayer.MEDIA_INFO_BUFFERING_END -> if (starved.remove(player) && player !== voice) match()
            MediaPlayer.MEDIA_INFO_AUDIO_NOT_PLAYING -> if (source() === player) silence()
        }
    }

    /** Brings the separate sound to where the picture is, for the press that it was started for. While the picture stands still, it rests. */
    private fun match() {
        val (film, voice) = (player?.takeIf { prepared } ?: return) to (voice?.takeIf { spoken } ?: return)
        rest()
        if (!counts(press ?: return) || !moves(film)) return
        tries = 0
        runCatching { send(voice, film.currentPosition) }
    }

    fun toggle() {
        if (current.isEmpty()) return
        paused = !paused
        val film = player?.takeIf { prepared } ?: return
        if (!paused) press?.let(::counts)
        runCatching { if (paused) film.pause() else { film.start(); pace(film) } }
        if (paused) rest() else { raise(); match() }
    }

    private fun rest() { runCatching { voice?.takeIf { spoken && it.isPlaying }?.pause() } }

    /** A player that rests must not get a speed, since that starts it. */
    private fun pace(player: MediaPlayer) { if (player.isPlaying && player.playbackParams.speed != speed) player.playbackParams = player.playbackParams.setSpeed(speed) }

    fun hurry(to: Float) {
        speed = to
        listOfNotNull(player?.takeIf { prepared }, voice?.takeIf { spoken }).forEach { runCatching { pace(it) } }
    }

    fun loop(on: Boolean) {
        loops = on
        player?.let { runCatching { it.isLooping = on && sounds.isEmpty() } }
    }

    /** Goes on from the same place in another size. */
    fun choose(height: Int) {
        if (height == quality) return
        quality = height
        val id = current
        val place = places.lastOrNull { it.id == id } ?: return
        val rests = paused
        // The new size is another player, so it is silent, unless the press for this video's sound is still unanswered.
        val waiting = press?.takeIf { it.player == null && it.film == id }
        if (!stop()) return
        current = id
        paused = rests
        press = waiting
        open(place)
    }

    /** The wanted height, or the largest one the phone's screen can use. */
    private fun <T> List<T>.fitting(height: (T) -> Int): T? =
        if (quality > 0) minByOrNull { kotlin.math.abs(height(it) - quality) } else filter { height(it) <= 720 }.maxByOrNull(height) ?: minByOrNull(height)

    /** Where the video is and how long it is, in milliseconds. */
    fun at(): Pair<Int, Int> = player?.takeIf { prepared }?.let { runCatching { it.currentPosition to it.duration }.getOrNull() }?.also { if (it.first > 0) positions[current] = it.first } ?: (0 to 0)

    fun seek(to: Int) { player?.takeIf { prepared }?.let { positions[current] = to; runCatching { send(it, to) } } }

    /** Sends a [player] to another place. A separate sound rests while the picture is on its way, and joins it there. */
    private fun send(player: MediaPlayer, to: Int) {
        jumps++
        player.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST)
        if (player !== voice) { seeking = true; rest() }
    }

    /** The file for the picture and the file for the sound that a playlist names. */
    private suspend fun files(url: String): Pair<String, String>? {
        val lines = String(fetch(url) ?: return null).lines()
        val best = lines.indices.mapNotNull { at ->
            val shape = Regex("RESOLUTION=(\\d+)x(\\d+)").find(lines[at])?.destructured ?: return@mapNotNull null
            val name = lines.getOrNull(at + 1)?.takeIf { it.startsWith("CMAF_") } ?: return@mapNotNull null
            minOf(shape.component1().toInt(), shape.component2().toInt()) to name
        }
        val name = best.fitting { it.first }?.second ?: return null
        qualities = best.map { it.first }.distinct().sortedDescending()
        val voice = lines.filter { "TYPE=AUDIO" in it }.mapNotNull { Regex("URI=\"(CMAF_AUDIO_(\\d+)[^\"]*)\"").find(it)?.destructured }.maxByOrNull { it.component2().toInt() }?.component1().orEmpty()
        fun file(name: String) = url.substringBefore('?').substringBeforeLast('/') + "/" + name.substringBefore('?').replace(".m3u8", ".mp4")
        return file(name) to if (voice.isEmpty()) "" else file(voice)
    }

    internal fun attach(id: String, video: Video, view: TextureView, texture: SurfaceTexture, fit: Boolean) {
        val place = Place(id, view, texture, Surface(texture), fit, video)
        places += place
        if (id != current) return
        player?.let { runCatching { it.setSurface(place.surface) }; free(); fill(view); return }
        if (loading?.isActive != true) open(place)
    }

    private fun open(place: Place) {
        val id = place.id
        val cuts = place.video.cuts
        val url = if (id in refused || cuts.isEmpty()) place.video.source else cuts.fitting { it.short }!!.url
        if (!playable(url)) return
        if (".m3u8" !in url) {
            qualities = if (id in refused) emptyList() else cuts.map { it.short }.distinct().sortedDescending()
            return load(id, url)
        }
        loading = scope.launch {
            val found = files(url)
            if (current != id || player != null) return@launch
            sounds = found?.second.orEmpty()
            silent = found != null && sounds.isEmpty()
            if (silent) silence()
            load(id, found?.first ?: url)
        }
    }

    /**
     * Some of Reddit's servers give a file only from its start, so a jump to a later place in it fails. The playlist
     * then plays from the same place. If that fails too, the video starts over, and only after that does it count as failed.
     */
    private fun broke(id: String) {
        val place = places.lastOrNull { it.id == id }
        val spare = place != null && place.video.cuts.isNotEmpty() && playable(place.video.source) && refused.add(id)
        val at = positions[id] ?: 0
        val rests = paused
        // A press that no player has answered yet waits for the next one. A video that was already heard has to be pressed again.
        val waiting = press?.takeIf { it.player == null }
        if (!stop()) return
        if (place == null || !spare && at == 0) { failed = id; return }
        if (spare) positions[id] = at else positions.remove(id)
        current = id
        paused = rests
        press = waiting
        open(place)
    }

    private fun load(id: String, url: String) {
        val place = places.lastOrNull { it.id == id } ?: return
        val apart = sounds.isNotEmpty()
        val next = MediaPlayer()
        player = next
        runCatching {
            next.setDataSource(context, Uri.parse(url))
            next.setSurface(place.surface)
            next.isLooping = loops && !apart
            next.setOnCompletionListener {
                if (player === next) runCatching {
                    send(next, 0)
                    if (!loops) paused = true
                    if (paused) rest() else { press?.let(::counts); next.start(); pace(next) }
                }
            }
            next.setVolume(0f, 0f)
            next.setOnVideoSizeChangedListener { _, width, height -> size = width to height; places.forEach { if (it.id == id) fill(it.view) } }
            next.setOnInfoListener { _, what, _ -> if (player === next) { told(next, what); if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) drawn = true }; false }
            next.setOnErrorListener { _, _, _ -> if (player === next) broke(id); true }
            next.setOnSeekCompleteListener { if (player === next) { seeking = false; raise(); if (paused) drawn = true else match() } }
            next.setOnPreparedListener {
                if (player === next) {
                    prepared = true
                    if (sounds.isEmpty() && ".m3u8" !in url && mute(next)) { silent = true; silence() }
                    // A seek also draws the picture of a video that stays paused.
                    val from = positions[id] ?: 0.takeIf { paused }
                    from?.let { send(next, it) }
                    if (!paused) { next.start(); runCatching { pace(next) } }
                    // A file that can't be played from a later place fails at that jump, so its sound waits for the end of it.
                    if (from == null) raise()
                }
            }
            next.prepareAsync()
        }.onFailure { if (player === next) broke(id) }
    }

    /** Whether the phone lists what is in this file, and none of it is or may be sound. */
    private fun mute(source: MediaPlayer): Boolean {
        val kinds = runCatching { source.trackInfo.map { it.trackType } }.getOrNull() ?: return false
        return TrackInfo.MEDIA_TRACK_TYPE_VIDEO in kinds && TrackInfo.MEDIA_TRACK_TYPE_AUDIO !in kinds && TrackInfo.MEDIA_TRACK_TYPE_UNKNOWN !in kinds
    }

    internal fun detach(texture: SurfaceTexture) {
        val place = places.find { it.texture === texture } ?: return
        val shown = places.lastOrNull { it.id == place.id } === place
        places -= place
        if (place.id == current && shown) {
            val below = places.lastOrNull { it.id == current }
            // The viewer draws the same video in a moment. Until then the video keeps this surface, since it stops without one.
            if (below == null && held) { free(); left = place; return }
            if (below == null) stop() else { runCatching { player?.setSurface(below.surface) }; fill(below.view) }
        }
        closing.execute { place.surface.release(); texture.release() }
    }

    private fun free() {
        val place = left ?: return
        left = null
        closing.execute { place.surface.release(); place.texture.release() }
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
        /** How long a press for the sound counts, in milliseconds. */
        private const val PATIENCE = 8_000L
        /** How far a separate sound may be from its picture, in milliseconds, and how often it looks for a better place. */
        private const val APART = 250
        private const val TRIES = 3
        /** How often a player is looked at until it is seen to run, in milliseconds. */
        private const val LOOK = 100L
        /** How far it has to come for that, how far the reports can be ahead of the clock, and how long one may stay the same. */
        private const val ENOUGH = 150
        private const val AHEAD = 250
        private const val STALL = 1_500
        fun playable(url: String) = runCatching { java.net.URL(url) }.getOrNull()?.let { it.protocol == "https" && (it.host == "redd.it" || it.host.endsWith(".redd.it")) } == true
    }
}

@Composable
fun Reel(playback: Playback, id: String, video: Video, modifier: Modifier, fit: Boolean = false) = AndroidView({ context ->
    TextureView(context).apply {
        isOpaque = false
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = playback.attach(id, video, this@apply, surface, fit)
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = playback.fill(this@apply)
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { playback.detach(surface); return false }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }
}, modifier)
