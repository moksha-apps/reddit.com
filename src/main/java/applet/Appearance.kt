package applet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Look(val label: String) { MOKSHA("Moksha theme"), LIGHT("Classic Light"), DARK("Classic Dark") }

enum class TextSize(val label: String, val scale: Float) {
    NORMAL("Medium", 1f), LARGE("Large", 1.15f), LARGER("Larger", 1.3f)
}

enum class Density(val label: String, val detail: String) {
    CARD("Card", "Full pictures and a text preview"), CLASSIC("Classic", "Title with a small picture"), COMPACT("Compact", "Titles only, most per screen")
}

/**
 * How the applet looks and moves. These choices belong to this phone, not to an account. Without [keeps] a change holds
 * until the applet closes, and nothing is stored.
 */
class Appearance(private val store: SharedPreferences, private val keeps: Boolean = true) {
    private val stored = store.all
    /** What is stored for a choice but can't be one, because it is of another kind. */
    private val wrong = mutableSetOf<String>()
    var look by choice("look", Look.MOKSHA, Look.entries)
    var density by choice("density", Density.CARD, Density.entries)
    var textSize by choice("textSize", TextSize.NORMAL, TextSize.entries)
    var tapMedia by switch("tapMedia", false)
    var mobilePictures by switch("mobilePictures", true)
    var autoplay by switch("autoplay", false)
    var wifiFilms by switch("wifiFilms", true)
    /** The phone pays for what it loads now, as on mobile data. */
    var metered by mutableStateOf(false)
    /** A picture waits for a tap. */
    val asks get() = tapMedia || metered && !mobilePictures
    /** Videos start by themselves. */
    val plays get() = autoplay && !(metered && wifiFilms)
    var swipes by switch("swipes", false)
    var swipeRight by choice("swipeRight", Swipe.UPVOTE, Swipe.entries)
    var swipeLeft by choice("swipeLeft", Swipe.SAVE, Swipe.entries)
    /** Adult pictures stay covered until they are tapped. */
    var blur by switch("blur", true)

    fun palette(): Palette = when (look) {
        Look.LIGHT -> Light
        Look.DARK -> Dark
        Look.MOKSHA -> MokshaLight
    }

    private fun <T : Enum<T>> choice(key: String, first: T, all: List<T>) =
        Kept(all.find { it.name == value<String>(key) } ?: first) { if (keeps) store.edit().putString(key, it.name).apply() }
    private fun switch(key: String, first: Boolean) = Kept(value<Boolean>(key) ?: first) { if (keeps) store.edit().putBoolean(key, it).apply() }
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
         * Reads the choices, on a thread that may wait for the disk. What can't be read is copied before anything can be
         * stored, and only then taken out. [told] hears what the reader should know about that.
         */
        internal fun read(context: Context, told: (String) -> Unit): Appearance {
            val store = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
            val read = Appearance(store)
            if (read.wrong.isEmpty() && !context.unreadable("appearance")) return read
            val done = context.empty("appearance", read.wrong) == Emptied.DONE
            told(if (done) "Some appearance settings couldn’t be read, so they’re back to how they were at first. A copy of the file was kept."
                else "Some appearance settings couldn’t be read, and changes to them last only until you close the app.")
            return Appearance(store, done)
        }
    }
}
