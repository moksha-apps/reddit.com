package applet

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Look(val label: String) { SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark"), MOKSHA("moksha-light-theme") }

enum class Density(val label: String) { CARD("Card"), COMPACT("Compact"), CLASSIC("Classic") }

/** How the applet looks and moves. These choices belong to this phone, not to an account. */
class Appearance(private val store: SharedPreferences) {
    var look by choice("look", Look.SYSTEM, Look.entries)
    var density by choice("density", Density.CARD, Density.entries)
    var autoplay by switch("autoplay", true)
    var swipes by switch("swipes", false)
    /** Adult pictures stay covered until they are tapped. */
    var blur by switch("blur", true)

    fun palette(night: Boolean): Palette = when (look) {
        Look.SYSTEM -> if (night) Dark else Light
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
