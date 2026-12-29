package applet

import android.content.Context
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
    getSharedPreferences(name, Context.MODE_PRIVATE).all.isEmpty() && stored(name).any { it.exists() && !blank(it) }

/** Whether [file] is complete and holds no value. It has to be read to its end, so one that breaks off is not blank. */
internal fun blank(file: File) = runCatching {
    var elements = 0
    file.inputStream().use {
        SAXParserFactory.newInstance().newSAXParser().parse(it, object : DefaultHandler() {
            override fun startElement(uri: String?, local: String?, name: String?, values: Attributes?) {
                check(elements++ == 0 && (name.isNullOrEmpty() && local == "map" || name == "map"))
            }
            override fun characters(text: CharArray, start: Int, length: Int) = check(String(text, start, length).isBlank())
        })
    }
    elements == 1
}.getOrDefault(false)

/** Copies what is stored under [name], byte for byte, to where no preferences are read from. False when any of it is not on the disk there. */
internal fun Context.keepAside(name: String) = runCatching {
    val now = System.currentTimeMillis()
    for (old in stored(name)) if (old.exists()) FileOutputStream(File(noBackupFilesDir, "${old.name}.$now")).use { out ->
        old.inputStream().use { it.copyTo(out) }
        out.fd.sync()
    }
}.isSuccess
