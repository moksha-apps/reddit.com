package applet

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * What rows on screen ask Reddit by themselves, for one account. [WORKERS] questions run at a time, each thing is asked
 * about once however many rows show it, and an answer counts for a while. When Reddit slows down or fails, all of them
 * wait, longer each time.
 */
class Asks(private val live: Live) {
    private val workers = Semaphore(WORKERS)
    private val flying = HashMap<String, Job>()
    /** How many rows still want each answer. */
    private val waiting = HashMap<String, Int>()
    /** When each thing may be asked about again. */
    private val next = HashMap<String, Long>()
    private var failures = 0
    private var calm = 0L

    /** Asks about [value], unless that is answered or on its way. A question that Reddit already has goes on when the row leaves the screen. One that nobody waits for any more is not sent. */
    suspend fun ask(read: String, value: String, take: (Answer) -> Unit) {
        val key = "$read $value"
        if (rest(read, value) > 0) return
        val job = flying.getOrPut(key) {
            live.scope.launch {
                val owner = live.account.ownerScope
                workers.withPermit {
                    delay(calm - System.currentTimeMillis())
                    if (key !in waiting) return@withPermit
                    val answer = live.reader.read(read, (if (read == "post") "id" else "name") to value)
                    if (live.account.ownerScope != owner) return@withPermit
                    val now = System.currentTimeMillis()
                    if (answer.good || answer.status in SETTLED) { failures = 0; next[key] = now + KEPT; take(answer) }
                    else { calm = now + (PAUSE shl failures.coerceAtMost(6)); failures++; next[key] = calm }
                }
            }.also { job -> job.invokeOnCompletion { if (flying[key] === job) flying.remove(key) } }
        }
        waiting[key] = (waiting[key] ?: 0) + 1
        try { job.join() } finally { waiting.computeIfPresent(key) { _, count -> (count - 1).takeIf { it > 0 } } }
    }

    /** How long until this may be asked again. */
    fun rest(read: String, value: String) = ((next["$read $value"] ?: 0) - System.currentTimeMillis()).coerceAtLeast(0)

    /** Ends every question, because the account they were asked for is gone. */
    fun stop() {
        flying.values.toList().forEach { it.cancel() }
        flying.clear(); next.clear()
        failures = 0; calm = 0
    }

    private companion object {
        const val WORKERS = 2
        const val KEPT = 5 * 60_000L
        const val PAUSE = 5_000L
        /** Reddit answered, and asking again would change nothing soon. */
        val SETTLED = setOf("empty", "gate")
    }
}
