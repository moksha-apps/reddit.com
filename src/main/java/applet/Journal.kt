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

    enum class Result { STORED, CLEARED, FAILED }

    suspend fun open(owner: String, identity: Submission): Boolean = change(owner, identity, create = true) { _, entry ->
        entry.put("context", identity.context).put("command", identity.command).put("target", identity.target)
            .put("attempt", identity.attemptId).put("revision", identity.beforeRevision)
    } == Result.STORED

    suspend fun close(owner: String, identity: Submission): Boolean =
        change(owner, identity) { entries, _ -> entries.remove(identity.submissionId) } != Result.FAILED

    /** Remembers that the reader heard about it. */
    suspend fun told(owner: String, identity: Submission) {
        change(owner, identity) { _, entry -> entry.put("told", true) }
    }

    /** Recovery and a late answer can finish the same receipt. A missing entry is already cleared. */
    suspend fun know(owner: String, identity: Submission) =
        change(owner, identity) { _, entry -> entry.put("known", true) }

    /** The reader put it aside. It stays here, because Reddit never confirmed it. */
    suspend fun aside(owner: String, identity: Submission): Boolean =
        change(owner, identity) { _, entry -> entry.put("aside", true) } == Result.STORED

    /** [told]: the reader heard about it. [known]: Reddit answered it. [aside]: the reader put it aside, still unconfirmed. */
    data class Left(val identity: Submission, val told: Boolean, val known: Boolean, val aside: Boolean)

    private fun JSONObject.read(id: String): Left {
        fun required(key: String) = opt(key) as? String ?: throw JSONException("Missing receipt field")
        fun flag(key: String) = if (!has(key)) false else opt(key) as? Boolean ?: throw JSONException("Invalid receipt state")
        val identity = Submission(required("context"), required("command"), required("target"), id, required("attempt"), required("revision"))
        return Left(identity, flag("told"), flag("known"), flag("aside"))
    }

    /** What is still here, or null when it can't be read. Then nobody knows what was sent before. */
    suspend fun left(owner: String): List<Left>? = lock.withLock {
        try {
            val stored = session.get(COLLECTION, ownerKey(owner), Json)?.value ?: return emptyList()
            stored.keys().asSequence().map { id -> stored.getJSONObject(id).read(id) }.toList()
        } catch (_: ClientFailure) { null } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }
    }

    /** Compare every field while locked. Only absence is idempotent. A damaged or different receipt stays intact. */
    private suspend fun change(
        owner: String, identity: Submission, create: Boolean = false, edit: (JSONObject, JSONObject) -> Unit,
    ): Result = lock.withLock {
        try {
            val key = ownerKey(owner)
            val stored = session.get(COLLECTION, key, Json)
            val entries = stored?.value ?: JSONObject()
            val id = identity.submissionId
            val entry = when {
                create && entries.has(id) -> return@withLock Result.FAILED
                create -> JSONObject().also { entries.put(id, it) }
                !entries.has(id) -> return@withLock Result.CLEARED
                else -> entries.getJSONObject(id).also {
                    if (it.read(id).identity != identity) return@withLock Result.FAILED
                }
            }
            edit(entries, entry)
            session.put(COLLECTION, key, entries, stored?.revision, Json)
            Result.STORED
        } catch (_: ClientFailure) { Result.FAILED }
        catch (_: JSONException) { Result.FAILED }
        catch (_: IllegalArgumentException) { Result.FAILED }
    }

    private companion object { const val COLLECTION = "operations" }
}
