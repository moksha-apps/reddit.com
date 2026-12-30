package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class Look(val label: String) { MOKSHA("Moksha theme"), LIGHT("Classic Light"), DARK("Classic Dark") }

enum class TextSize(val label: String, val scale: Float) {
    NORMAL("Medium", 1f), LARGE("Large", 1.15f), LARGER("Larger", 1.3f)
}

enum class Density(val label: String, val detail: String) {
    CARD("Card", "Full pictures and a text preview"), CLASSIC("Classic", "Title with a small picture"), COMPACT("Compact", "Titles only, most per screen")
}

/**
 * How the applet looks and moves. These choices belong to this phone, not to an account. While the file is [damaged]
 * nothing is stored: a change holds here and [waits] hears of it, until [mend] has copied the file and put it right.
 */
class Appearance(private val store: SharedPreferences, unreadable: Boolean = false) {
    private val stored = store.all
    /** What is stored for a choice but can't be one, because it is of another kind. */
    private val wrong = mutableSetOf<String>()
    /** What was chosen here while the file is damaged. */
    private val waiting = mutableMapOf<String, Any>()
    private val mending = Mutex()
    /** The damaged file, as it was found, is on the disk a second time. */
    private var copied = false
    internal var waits: () -> Unit = {}
    var look by choice("look", Look.MOKSHA, Look.entries)
    var density by choice("density", Density.CARD, Density.entries)
    var textSize by choice("textSize", TextSize.NORMAL, TextSize.entries)
    var tapMedia by switch("tapMedia", false)
    var mobilePictures by switch("mobilePictures", true)
    var autoplay by switch("autoplay", false)
    var wifiFilms by switch("wifiFilms", true)
    /** The phone pays for what it loads now, as on mobile data. */
    var metered by mutableStateOf(false)
    /** The phone has a network. */
    var online by mutableStateOf(true)
    /** A picture waits for a tap. */
    val asks get() = tapMedia || metered && !mobilePictures
    /** Videos start by themselves. */
    val plays get() = autoplay && !(metered && wifiFilms)
    var swipes by switch("swipes", false)
    var swipeRight by choice("swipeRight", Swipe.UPVOTE, Swipe.entries)
    var swipeLeft by choice("swipeLeft", Swipe.SAVE, Swipe.entries)
    /** Adult pictures stay covered until they are tapped. */
    var blur by switch("blur", true)
    // Below the choices, because reading them is what finds the wrong ones.
    internal var damaged = unreadable || wrong.isNotEmpty()
        private set

    fun palette(): Palette = when (look) {
        Look.LIGHT -> Light
        Look.DARK -> Dark
        Look.MOKSHA -> MokshaLight
    }

    private fun <T : Enum<T>> choice(key: String, first: T, all: List<T>) =
        Kept(all.find { it.name == value<String>(key) } ?: first) { keep(key, it.name) }
    private fun switch(key: String, first: Boolean) = Kept(value<Boolean>(key) ?: first) { keep(key, it) }
    private fun keep(key: String, value: Any) {
        if (damaged) { waiting[key] = value; waits() } else store.edit().store(key, value).apply()
    }

    /** How an attempt to store choices in the place of a damaged file ended. */
    internal enum class Mended { SAVED, NOT_COPIED, NOT_SAVED }

    /**
     * Copies the damaged file, takes out what can't be read and stores what was chosen since. Only a choice somebody made
     * may lead here, never a read. It is over once the disk has every choice. Until then all of them still wait.
     */
    internal suspend fun mend(context: Context): Mended = mending.withLock {
        if (!damaged) return@withLock Mended.SAVED
        if (!copied) copied = withContext(Dispatchers.IO) { context.keepAside("appearance") }
        if (!copied) return@withLock Mended.NOT_COPIED
        // Another choice can be made while the disk works, so it goes round until none is left.
        while (waiting.isNotEmpty()) {
            val now = waiting.toMap()
            val out = wrong.toList()
            val saved = withContext(Dispatchers.IO) {
                store.edit().apply { out.forEach(::remove); for ((key, value) in now) store(key, value) }.commit()
            }
            if (!saved) return@withLock Mended.NOT_SAVED
            wrong.clear()
            for ((key, value) in now) waiting.remove(key, value)
        }
        damaged = false
        Mended.SAVED
    }

    private inline fun <reified T> value(key: String): T? {
        val found = stored[key] ?: return null
        if (found !is T) wrong += key
        return found as? T
    }

    private class Kept<T>(first: T, private val keep: (T) -> Unit) : ReadWriteProperty<Any?, T> {
        private var held by mutableStateOf(first)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = held
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { held = value; keep(value) }
    }
    companion object {
        /**
         * Reads the choices, on a thread that may wait for the disk, and writes nothing. In the place of what can't be read
         * stands what it was at first. [told] hears what the reader should know about that.
         */
        internal fun read(context: Context, told: (String) -> Unit): Appearance {
            val store = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
            val read = Appearance(store, context.unreadable("appearance"))
            if (read.damaged) told("Some appearance settings couldn’t be read, so they look as they did at first. The file stays as it is until you change one.")
            return read
        }
    }
}
