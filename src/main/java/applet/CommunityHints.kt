package applet

import androidx.compose.runtime.*
import computer.nirvana.moksha.sdk.reconcileLatest
import kotlinx.coroutines.withTimeout

/**
 * Shared by Reddit search and the community picker. Each edit has its own identity even when
 * typing A, B, A completes in one frame. Never show an earlier suggestion under a new query.
 */
class CommunityHints(initial: String = "") {
    private class Edit(val text: String)
    private data class Request(val edit: Edit, val proof: Any)
    private var edit by mutableStateOf(Edit(initial))
    private var completed by mutableStateOf<Request?>(null)
    private var result by mutableStateOf(Result())
    private var refused by mutableStateOf<Any?>(null)
    var text: String
        get() = edit.text
        set(value) { if (value != text) edit = Edit(value) }

    fun retry() { edit = Edit(text) }

    class Result(
        val rows: List<Community> = emptyList(),
        val loading: Boolean = false,
        val failed: Boolean = false,
        val blocked: Boolean = false,
    )

    @Composable
    fun suggestions(live: Live, limit: Int, eligible: () -> Boolean): Result {
        val enabled by rememberUpdatedState(eligible)
        val proof by live.account.proof.collectAsState()
        fun request(): Request? {
            if (!enabled() || text.trim().length < 2 || proof != live.account.proof.value) return null
            return Request(edit, live.account.stand ?: return null)
        }
        fun finish(query: Request?, answer: Answer?) {
            if (query == null) return
            val blocked = answer?.code in listOf(401, 403, 429)
            if (blocked) refused = query.proof
            result = if (answer?.good == true) {
                val rows = answer.rows.filterIsInstance<Community>().distinctBy { it.id }.take(limit)
                live.marks.take(rows)
                Result(rows)
            } else Result(failed = true, blocked = blocked)
            completed = query
        }
        LaunchedEffect(live, this@CommunityHints) {
            snapshotFlow { request() }.reconcileLatest(
                quietMs = Motion.typing,
                wanted = { it != null && it == request() && it != completed && it.proof != refused },
                read = { query, current ->
                    val words = requireNotNull(query).edit.text.trim()
                    withTimeout(8_000) {
                        live.reader.read("search", "at" to Site.search(words, "communities", "", "", ""), wanted = current)
                    }
                },
                failed = { query, _ -> finish(query, null) },
                publish = ::finish,
            )
        }
        val wanted = request() ?: return Result()
        if (wanted.proof == refused) return Result(failed = true, blocked = true)
        return if (wanted == completed) result else Result(loading = true)
    }
}
