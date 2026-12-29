package applet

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

/** How the applet looks and moves. These choices belong to this phone, not to an account. */
class Appearance(private val store: SharedPreferences) {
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
        Kept(all.find { it.name == store.getString(key, null) } ?: first) { store.edit().putString(key, it.name).apply() }
    private fun switch(key: String, first: Boolean) = Kept(store.getBoolean(key, first)) { store.edit().putBoolean(key, it).apply() }

    private class Kept<T>(first: T, private val keep: (T) -> Unit) : ReadWriteProperty<Any?, T> {
        private var held by mutableStateOf(first)
        override fun getValue(thisRef: Any?, property: KProperty<*>) = held
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { held = value; keep(value) }
    }
}
