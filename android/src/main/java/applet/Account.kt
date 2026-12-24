package applet

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import computer.nirvana.moksha.client.ClientFailure
import computer.nirvana.moksha.contracts.Bounds
import computer.nirvana.moksha.contracts.Query
import computer.nirvana.moksha.sdk.FeedState
import computer.nirvana.moksha.sdk.Session
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

@Immutable
data class Self(val id: String, val name: String)

enum class Phase { STARTING, SIGN_IN, GUEST, READY, STUCK }

/**
 * Who is signed in, and whether that is proven right now.
 *
 * Every move of the page that stays on Reddit's front ends the proof. [proof] is 0 without one and a new number with
 * each fresh one, so whatever reads private data waits for a number above 0.
 */
class Account(private val session: Session, private val scope: CoroutineScope, private val signedIn: suspend () -> Unit, private val changed: () -> Unit) {
    var phase by mutableStateOf(Phase.STARTING)
        private set
    var self by mutableStateOf<Self?>(null)
        private set
    /** Private rows are hidden: the reader was away, and may have changed the account there. */
    var covered by mutableStateOf(false)
        private set
    private val current = MutableStateFlow(0L)
    val proof: StateFlow<Long> = current.asStateFlow()
    private var count = 0L
    private val proving = Mutex()

    /** The page that holds the proof is in front, where nothing can be proven until the reader comes back. */
    var visiting = false
    /** Reddit's page says that someone is signed in. */
    private var here = false
    private var slow: Job? = null

    fun start() {
        // This watch says nothing about the person. While it is open the host also reports moves the website makes.
        scope.launch {
            session.observe(Query(MAIN, "session", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)) { JSONObject(it) }.use { watch ->
                watch.states.collectLatest { state ->
                    if (state !is FeedState.Rows) return@collectLatest
                    when (state.items.singleOrNull()?.value?.optJSONObject("value")?.optString("phase")) {
                        "ready" -> { if (phase == Phase.SIGN_IN || phase == Phase.GUEST) signedIn(); here = true; hold() }
                        "signin" -> { here = false; forget(); if (phase != Phase.GUEST) phase = Phase.SIGN_IN }
                    }
                }
            }
        }
        limit()
    }

    /** The reader hears about it when Reddit stays silent. */
    private fun limit() {
        slow?.cancel()
        slow = scope.launch { delay(30_000); if (phase == Phase.STARTING) phase = Phase.STUCK }
    }

    /** Reads without an account. */
    fun browse() { if (phase == Phase.SIGN_IN) phase = Phase.GUEST }
    fun leaveGuest() { if (phase == Phase.GUEST) phase = Phase.SIGN_IN }

    fun cover() {
        covered = true
        current.value = 0
    }

    fun lost() {
        current.value = 0
        if (!visiting && phase == Phase.READY) scope.launch { hold() }
    }

    /** Proves the account, and tries again for as long as a slow connection gets in the way. */
    private suspend fun hold() {
        while (here && !visiting && current.value == 0L) { prove(); if (current.value == 0L) delay(1_500) }
    }

    /** Proves the account again and returns whether it is still the same person. */
    suspend fun prove(): Boolean = proving.withLock {
        if (current.value != 0L) return true
        val found = withTimeoutOrNull(12_000) {
            while (!visiting) {
                val proven = try { session.verifyAccount(MAIN) } catch (_: ClientFailure) { false }
                val person = if (proven) read() else null
                if (person != null) return@withTimeoutOrNull person
                delay(120)
            }
            null
        }
        if (found == null) {
            if (phase == Phase.READY && !visiting) phase = Phase.STUCK
            return false
        }
        val before = self
        if (before != null && before.id != found.id) forget()
        self = found
        phase = Phase.READY
        covered = false
        current.value = ++count
        before == null || before.id == found.id
    }

    private suspend fun read(): Self? = withTimeoutOrNull(2_000) {
        try {
            session.observe(Query(MAIN, "self", emptyMap(), "account", emptyList(), "private"), Bounds(0, 1)) { JSONObject(it) }.use { watch ->
                watch.states.mapNotNull { state ->
                    when (state) {
                        is FeedState.Rows -> state.items.singleOrNull()?.value?.optJSONObject("value")?.let { Self(it.optString("id"), it.optString("name")) }?.takeIf { it.id.isNotEmpty() }
                        is FeedState.Failed, FeedState.Closed -> Self("", "")
                        FeedState.Loading -> null
                    }
                }.first().takeIf { it.id.isNotEmpty() }
            }
        } catch (_: ClientFailure) { null }
    }

    fun retry() {
        phase = if (self == null) Phase.STARTING else Phase.READY
        scope.launch {
            limit()
            if (here) { hold(); return@launch }
            // Without a connection the page never arrived, so there is nothing to prove until it is loaded again.
            try { session.loadPath(MAIN, "/") } catch (_: ClientFailure) { phase = Phase.STUCK }
        }
    }

    /** Someone else is signed in, or nobody. Nothing of the last person may stay. */
    private fun forget() {
        current.value = 0
        if (self != null) changed()
        self = null
    }
}
