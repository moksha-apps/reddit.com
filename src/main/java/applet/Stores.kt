package applet

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.FileOutputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/** The files Android keeps the preferences [name] in. The second one is there only while the first is being replaced. */
internal fun Context.stored(name: String) = listOf("$name.xml", "$name.xml.bak").map { File(dataDir, "shared_prefs/$it") }

/**
 * Whether something is stored under [name] that Android could not read. It answers such a file with no values at all, and
 * the next change replaces the file. So no values are believed only when there is no file, or a whole one that holds none.
 */
internal fun Context.unreadable(name: String) =
    getSharedPreferences(name, Context.MODE_PRIVATE).all.keys.all { it == MARK } && stored(name).any { it.exists() && !blank(it) }

/** A value that goes in and out again, because Android writes no file when nothing in it changes. It says nothing by itself. */
private const val MARK = "reopened"

/** Whether [file] is complete and holds no value but [MARK]. It has to be read to its end, so one that breaks off is not blank. */
internal fun blank(file: File) = runCatching {
    var elements = 0
    file.inputStream().use {
        SAXParserFactory.newInstance().newSAXParser().parse(it, object : DefaultHandler() {
            override fun startElement(uri: String?, local: String?, name: String?, values: Attributes?) {
                check(if (elements++ == 0) (name.isNullOrEmpty() && local == "map" || name == "map") else values?.getValue("name") == MARK)
            }
            override fun characters(text: CharArray, start: Int, length: Int) = check(String(text, start, length).isBlank())
        })
    }
    elements > 0
}.getOrDefault(false)

/** Copies what is stored under [name], byte for byte, to where no preferences are read from. False when any of it is not on the disk there. */
internal fun Context.keepAside(name: String) = runCatching {
    val now = System.currentTimeMillis()
    for (old in stored(name)) if (old.exists()) FileOutputStream(File(noBackupFilesDir, "${old.name}.$now")).use { out ->
        old.inputStream().use { it.copyTo(out) }
        out.fd.sync()
    }
}.isSuccess

/** How an attempt to put an empty store in the place of a damaged one ended. */
internal enum class Emptied { DONE, NOT_COPIED, NOT_REPLACED }

/**
 * Keeps the bytes stored under [name], then takes [out] of the store and writes it anew. With nothing left in it that
 * is an empty one. The damaged file is only given up once its copy is on the disk.
 */
internal fun Context.empty(name: String, out: Set<String> = emptySet()): Emptied {
    if (!keepAside(name)) return Emptied.NOT_COPIED
    val prefs = getSharedPreferences(name, Context.MODE_PRIVATE)
    if (!prefs.edit().apply { out.forEach(::remove) }.putString(MARK, "").commit()) return Emptied.NOT_REPLACED
    prefs.edit().remove(MARK).apply()
    return Emptied.DONE
}

/** Puts [value] in as the kind of value it is. */
internal fun SharedPreferences.Editor.store(key: String, value: Any?) = when (value) {
    is String -> putString(key, value)
    is Boolean -> putBoolean(key, value)
    is Int -> putInt(key, value)
    is Long -> putLong(key, value)
    is Float -> putFloat(key, value)
    is Set<*> -> putStringSet(key, value.mapTo(HashSet()) { it.toString() })
    else -> this
}
