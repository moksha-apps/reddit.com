package applet

import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.runtime.Submission
import computer.nirvana.moksha.sdk.Session
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

/** A name for what is stored for one account, which does not say whose it is. */
fun ownerKey(owner: String) = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).joinToString("") { "%02x".format(it) }

/** Writes on their way to Reddit, by account. It holds identifiers only: no text and no names. */
class Journal(private val session: Session) {
    private val lock = Mutex()

    suspend fun open(owner: String, identity: Submission): Boolean = change(owner) {
        it.put(identity.submissionId, JSONObject().put("context", identity.context).put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision))
    }

    suspend fun close(owner: String, identity: Submission): Boolean = change(owner) { it.remove(identity.submissionId) }

    /** Remembers that the reader heard about it. */
    suspend fun told(owner: String, identity: Submission) { change(owner) { it.optJSONObject(identity.submissionId)?.put("told", true) } }

    /** Remembers that Reddit's answer arrived, so that only the host still has to clear it. */
    suspend fun know(owner: String, identity: Submission) { change(owner) { it.optJSONObject(identity.submissionId)?.put("known", true) } }

    /** The reader put it aside. It stays here, because Reddit never confirmed it. */
    suspend fun aside(owner: String, identity: Submission): Boolean = change(owner) { it.optJSONObject(identity.submissionId)?.put("aside", true) }

    /** Stores that the leave [name] was used. True only the first time, and only once that is stored. */
    suspend fun spend(name: String): Boolean = lock.withLock {
        try {
            if (session.get(COLLECTION, ownerKey(name), Json) != null) return false
            session.put(COLLECTION, ownerKey(name), JSONObject().put("used", true), null, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    /** [told]: the reader heard about it. [known]: Reddit answered it. [aside]: the reader put it aside, still unconfirmed. */
    data class Left(val identity: Submission, val told: Boolean, val known: Boolean, val aside: Boolean)

    /** What is still here, or null when it can't be read. Then nobody knows what was sent before. */
    suspend fun left(owner: String): List<Left>? = lock.withLock {
        try {
            val stored = session.get(COLLECTION, ownerKey(owner), Json)?.value ?: return emptyList()
            stored.keys().asSequence().map { id ->
                val entry = stored.getJSONObject(id)
                Left(Submission(entry.getString("context"), entry.getString("command"), entry.getString("target"), id, entry.getString("attempt"), entry.getString("revision")), entry.optBoolean("told"), entry.optBoolean("known"), entry.optBoolean("aside"))
            }.toList()
        } catch (_: ClientFailure) { null } catch (_: JSONException) { null }
    }

    private suspend fun change(owner: String, edit: (JSONObject) -> Unit): Boolean = lock.withLock {
        try {
            val stored = session.get(COLLECTION, ownerKey(owner), Json)
            val value = stored?.value ?: JSONObject()
            edit(value)
            session.put(COLLECTION, ownerKey(owner), value, stored?.revision, Json)
            true
        } catch (_: ClientFailure) { false }
    }

    private companion object { const val COLLECTION = "operations" }
}
