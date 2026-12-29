package applet

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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

enum class ReaderState { WAITING, CONNECTED, UNAVAILABLE, TIMEOUT }

enum class Phase { STARTING, SIGN_IN, GUEST, READY, STUCK }

/**
 * Who is signed in, and whether that is proven right now.
 *
 * Every move of the page that stays on Reddit's front ends the proof. [proof] is 0 without one and a new number with
 * each fresh one, so whatever reads private data waits for a number above 0.
 */
class Account(private val session: Session, private val scope: CoroutineScope, private val signedIn: suspend () -> Unit, private val covering: () -> Unit, private val changed: () -> Unit) {
    var phase by mutableStateOf(Phase.STARTING)
        private set
    private val reader = MutableStateFlow(ReaderState.WAITING)
    val connection = reader.asStateFlow()
    var onPopular = false
        private set
    var popularNotice by mutableStateOf("")
        private set
    private var openingPopular = false
    private var document = ""
    private var replacing = ""
    private var visitedPopular: String? = null
    var ownerScope by mutableStateOf<String?>(null)
        private set
    var self by mutableStateOf<Self?>(null)
        private set
    /** Private rows are hidden: the reader was away, and may have changed the account there. */
    var covered by mutableStateOf(false)
        private set
    /** How often the page was covered. What was started before the last time does not count any more. */
    var losses by mutableIntStateOf(0)
        private set
    private val current = MutableStateFlow(0L)
    val proof: StateFlow<Long> = current.asStateFlow()
    private var count = 0L
    private val proving = Mutex()

    /** Reddit itself is in front, where nothing can be proven until the reader comes back. */
    var visiting = false
        set(value) { field = value; if (value) signedOut = false }
    /**
     * The page that is open now shows Reddit's own sign-in control. A page that only says nothing about a person is no
     * evidence, and neither is anything read before the last visit or in another document.
     */
    var signedOut by mutableStateOf(false)
        private set
    /** Reddit's page is there and names nobody. It is still being drawn, so whether somebody is signed in is not known yet. */
    var open by mutableStateOf(false)
        private set
    /** Reddit's page says that someone is signed in. */
    private var here = false
    private var slow: Job? = null
    @Volatile private var generation = 0L
    val guestReadable get() = phase == Phase.GUEST && !here && !visiting && !covered && self == null
    val guestGeneration get() = generation
    /** The reader was on Reddit itself, and may have changed the account there. The page would still show the last one. */
    private var doubt = false
    private var asks = 0L
    private var said: Deferred<String?>? = null

    fun start() {
        // This watch says nothing about the person. While it is open the host also reports moves the website makes.
        scope.launch {
            // It ends when the session does, which can be while it is still being opened. Only a session that lives on is watched again.
            while (session.failure.value == null) {
                try {
                    session.observeObjects(Query(MAIN, "session", emptyMap(), "memory", emptyList(), "memory"), Bounds(0, 1)).use { watch ->
                        watch.states.takeWhile { it !is FeedState.Closed && it !is FeedState.Failed }.collectLatest { state ->
                            if (state !is FeedState.Rows) return@collectLatest
                            val page = state.items.singleOrNull()?.value?.optJSONObject("value") ?: return@collectLatest
                            val status = page.optString("phase")
                            val mark = page.optString("mark")
                            // A late homepage snapshot cannot release a read waiting for the new Popular document.
                            if (openingPopular && status != "ready" && (mark == replacing ||
                                !page.optBoolean("popular") && status in setOf("signin", "public"))) return@collectLatest
                            if (document != mark && phase == Phase.GUEST) generation++
                            document = mark
                            signedOut = status == "signin" && !visiting
                            open = status == "public"
                            onPopular = page.optBoolean("popular")
                            popularNotice = page.optString("notice")
                            if (status == "pending") return@collectLatest
                            openingPopular = false
                            when (status) {
                                "unavailable" -> unavailable()
                                "public" -> {
                                    // The page is still being drawn after a move. What was open stays covered, and it gets its time to say who is here.
                                    if (self != null) again()
                                    else if (covered) unavailable()
                                    else {
                                        here = false
                                        reader.value = ReaderState.CONNECTED
                                    }
                                }
                                "ready" -> {
                                    reader.value = ReaderState.CONNECTED
                                    here = true
                                    // Somebody is here. Until it is known who, nobody is offered to sign in.
                                    if (phase == Phase.SIGN_IN) { phase = Phase.STARTING; limit() }
                                    if (visiting && self == null) signedIn()
                                    hold()
                                }
                                "signin" -> {
                                    reader.value = ReaderState.CONNECTED
                                    here = false
                                    // Adding a login button to the same public shell keeps the guest read valid.
                                    if (phase != Phase.GUEST) {
                                        forget()
                                        phase = Phase.SIGN_IN
                                    }
                                }
                            }
                        }
                    }
                } catch (_: ClientFailure) { }
                delay(500)
            }
        }
        limit()
    }

    /** The reader hears about it when Reddit stays silent. */
    private fun limit() {
        slow?.cancel()
        slow = scope.launch {
            delay(8_000)
            if (reader.value == ReaderState.WAITING) reader.value = ReaderState.TIMEOUT
            if (phase == Phase.STARTING) phase = Phase.STUCK
        }
    }

    /** The person known here has to be proven from the start, on a page that names nobody yet. */
    private fun again() {
        here = false
        reader.value = ReaderState.CONNECTED
        if (phase != Phase.READY) return
        cover()
        phase = Phase.STARTING
        limit()
    }

    /** A failed main document cannot answer feed requests or prove a private owner. */
    fun unavailable() {
        here = false
        signedOut = false
        if (self != null) cover() else generation++
        reader.value = ReaderState.UNAVAILABLE
        if (phase != Phase.GUEST) phase = Phase.STUCK
    }

    /** Only the explicit guest listing moves the main reader away from the homepage. */
    fun openPopular(refresh: Boolean = false) {
        if (phase != Phase.GUEST || visiting || here || covered || self != null) return
        if (refresh || !onPopular && !openingPopular) reload(true)
    }

    // A community retry or an account check must not send the reader back to Popular.
    fun reconnect() = reload(false)

    private fun reload(popular: Boolean) {
        popularNotice = ""
        openingPopular = popular
        replacing = document
        onPopular = false
        if (self != null) cover() else generation++
        if (phase != Phase.GUEST) phase = Phase.STARTING
        reader.value = ReaderState.WAITING
        here = false
        signedOut = false
        open = false
        limit()
        val attempt = generation
        scope.launch {
            if (attempt != generation || visiting) return@launch
            val opened = try { session.loadPath(MAIN, if (popular) Site.POPULAR else "/") }
                catch (_: ClientFailure) { false }
            if (!opened && attempt == generation) unavailable()
        }
    }

    /** Reads without an account. */
    fun browse() {
        if (self == null && !covered && !visiting) phase = Phase.GUEST
    }

    /** A website visit can change the account even on the other page. */
    fun visitingGuest(main: Boolean) {
        if (phase != Phase.GUEST) return
        visitedPopular = document.takeIf { main && onPopular }
        generation++
        openingPopular = false
    }

    fun guestReturned(main: Boolean): Boolean {
        val visited = visitedPopular
        visitedPopular = null
        if (here && main) {
            scope.launch { hold() }
            return false
        }
        // Only a return to the same visible Popular page can reuse its rendered cards.
        if (main && onPopular && reader.value == ReaderState.CONNECTED) return visited == document
        reconnect()
        return false
    }

    fun cover() {
        losses++
        covering()
        generation++
        covered = true
        current.value = 0
    }

    /** Reddit itself is opened. Nothing private comes back before Reddit has said who is signed in. */
    fun doubt() {
        doubt = true
        cover()
    }

    /** The reader closed Reddit. Asking who is signed in needs no proof, so both can happen at once. */
    fun returned() {
        if (doubt) said = scope.async { asked() }
    }

    fun lost() {
        if (phase != Phase.READY) { generation++; current.value = 0; return }
        cover()
        if (!visiting) scope.launch { hold() }
    }

    /** Proves the account, and tries again for as long as a slow connection gets in the way. */
    private suspend fun hold() {
        while (here && !visiting && current.value == 0L) {
            val guest = phase == Phase.GUEST
            val attempt = generation
            prove()
            if (guest) return
            // The page moved during the check. That says nothing against the person, so it is asked again at once.
            if (current.value == 0L) delay(if (attempt != generation) 40 else 1_500)
        }
    }

    /** Whose account this is, while that is proven. */
    val owner get() = ownerScope.takeIf { phase == Phase.READY && !covered && current.value != 0L }

    /** Who is reading and under which proof. It equals an earlier one only while neither changed. Null while nobody may see the page. */
    val stand: Any? get() = if (guestReadable) phase to generation else owner?.let { it to current.value }

    /** Asks the page once more whether it is still [person]. */
    suspend fun still(person: String): Boolean = try {
        owner == person && session.verifyAccount(MAIN) && session.accountScope(MAIN) == person && owner == person
    } catch (_: ClientFailure) { false }

    /** Proves the account again and returns whether it is still the same person. */
    suspend fun prove(): Boolean = proving.withLock {
        if (current.value != 0L) return true
        val attempt = generation
        val found = withTimeoutOrNull(12_000) {
            // Most checks come out right on the first or second try, so the first waits are short.
            var wait = 30L
            while (!visiting && attempt == generation) {
                val proven = try { session.verifyAccount(MAIN) } catch (_: ClientFailure) { false }
                val person = if (proven) read() else null
                if (person != null) return@withTimeoutOrNull person
                delay(wait)
                wait = (wait * 2).coerceAtMost(120)
            }
            null
        }
        if (attempt != generation || visiting) return false
        if (found == null) {
            if (phase == Phase.GUEST) unavailable()
            else if (phase == Phase.READY && !visiting) phase = Phase.STUCK
            return false
        }
        if (doubt) {
            val now = said?.await() ?: asked()
            if (attempt != generation || visiting) return false
            said = null
            if (now == null) {
                if (phase == Phase.READY && !visiting) phase = Phase.STUCK
                return false
            }
            if (now != found.id) {
                // The page is loaded again and then tells who it is. Until then nobody is.
                forget()
                here = false
                reconnect()
                return false
            }
            doubt = false
        }
        val verified = try { session.accountScope(MAIN) } catch (_: ClientFailure) { null }
        if (attempt != generation || visiting) return false
        if (verified == null) { phase = Phase.STUCK; return false }
        val before = self
        if (before != null && before.id != found.id) forget()
        if (before == null && phase == Phase.GUEST) changed()
        ownerScope = verified
        self = found
        phase = Phase.READY
        covered = false
        current.value = ++count
        before == null || before.id == found.id
    }

    /** Who Reddit itself says is signed in, or "nobody". Null when it does not answer. */
    private suspend fun asked(): String? = withTimeoutOrNull(10_000) {
        val key = JSONObject().put("kind", "me").put("nonce", "doubt ${++asks}").toString()
        try {
            session.observeObjects(Query(MAIN, "guest", mapOf("feedKey" to key), "memory", emptyList(), "memory"), Bounds(0, 4)).use { watch ->
                watch.states.mapNotNull { state ->
                    when (state) {
                        is FeedState.Rows -> {
                            val rows = state.items.mapNotNull { it.value.optJSONObject("value") ?: it.value }
                            // A reply can arrive in pieces, and only the last one is marked complete.
                            if (state.complete && rows.firstOrNull()?.optBoolean("done") == true) rows.firstOrNull { it.optString("k") == "me" }?.optString("id").orEmpty() else null
                        }
                        is FeedState.Failed, FeedState.Closed -> ""
                        FeedState.Loading -> null
                    }
                }.first().ifEmpty { null }
            }
        } catch (_: ClientFailure) { null }
    }

    private suspend fun read(): Self? = withTimeoutOrNull(2_000) {
        try {
            session.observeObjects(Query(MAIN, "self", emptyMap(), "account", emptyList(), "private"), Bounds(0, 1)).use { watch ->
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

    /** Someone else is signed in, or nobody. Nothing of the last person may stay. */
    private fun forget() {
        current.value = 0
        generation++
        doubt = false
        said?.cancel()
        said = null
        covered = false
        if (self != null) changed()
        ownerScope = null
        self = null
    }
}
