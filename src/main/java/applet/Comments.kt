package applet

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

internal data class CommentResult(val outcome: Outcome, val created: String = "")

/** Identity comes from the post and parent, never from matching the words in a user's history. */
internal data class ReplyTo(val id: String, val post: String, val path: String, val sub: String, val author: String) {
    val target = Actions.target("comment", id)
    fun request() = JSONObject().put("id", id).put("post", post).put("path", path).put("author", author)

    fun valid(): Boolean {
        if (readingPath(Site.ORIGIN + path) != path || !path.startsWith("/r/") ||
            author.isBlank() || author == "[deleted]" || !post.matches(Regex("t3_[a-z0-9]+"))) return false
        if (id != post && !id.matches(Regex("t1_[a-z0-9]+"))) return false
        val name = communityName(sub) ?: return false
        return name.equals(path.substringAfter("/r/").substringBefore("/"), true) &&
            answers(path, post, if (id == post) "" else id)
    }
}

/** Reddit's phone editor changes line breaks and lacks the formatting menu. Keep those drafts intact. */
internal fun plainComment(words: String): Boolean {
    if (words.isBlank() || words.length > 2_000 || words != words.trim() || words.startsWith("> ") ||
        words.any { it.code < 32 || it.code == 127 || it == '\u2028' || it == '\u2029' }) return false
    var formatted = false
    draftMarks(words) { _, _, _ -> formatted = true }
    return !formatted
}

/** Acknowledgement is available only after a fresh read of the original parent under the original proof. */
@Composable
internal fun ReplyReview(app: App, live: Live, reply: ReplyTo, title: String, attempt: String) {
    val page = remember { app.visits.top }
    val proof = remember { live.account.stand }
    val owner = remember { live.account.self }
    fun current() = app.live === live && app.visits.top === page && app.front && !app.away &&
        proof != null && live.account.stand == proof && owner != null && live.account.self?.id == owner.id &&
        live.actions.doubt(reply.target) == attempt
    var check by remember { mutableIntStateOf(0) }
    var answer by remember(check) { mutableStateOf<Answer?>(null) }
    LaunchedEffect(check) {
        answer = live.reader.read("reviewReply", "id" to reply.id, "post" to reply.post,
            "path" to reply.path, "author" to reply.author, wanted = ::current)
    }
    if (!current()) return
    SheetTitle("Check your comment")
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("r/${reply.sub} · u/${reply.author}", size = 13, color = colors.quiet, lines = 2)
        Label(title, size = 15, weight = FontWeight.Medium, lines = 3)
        val found = answer
        if (found == null) return@Column Label("Checking this discussion…", size = 15, color = colors.quiet)
        if (!found.good || found.head.optString("owner") != owner?.id || found.head.optString("parent") != reply.id ||
            found.head.optString("post") != reply.post || found.head.optString("path") != reply.path) {
            return@Column Banner("Reddit didn’t show this discussion. Your draft stays here.", action = "Try again") { check++ }
        }
        val rows = found.rows.filterIsInstance<Remark>().filter {
            it.post == reply.post && it.author == owner.name && (it.parent == reply.id ||
                reply.id == reply.post && it.parent.isEmpty() && it.depth == 0)
        }
        Label(if (rows.isEmpty()) "None of your replies appeared in this part of the discussion." else "Your visible replies",
            size = 14, color = colors.quiet)
        for (row in rows) {
            Label(glance(row.body), size = 15, lines = 5, height = 21f)
            Label(ago(row.at), size = 13, color = colors.quiet)
        }
        Label("Other replies may still be loading. Check for duplicates before posting again.", size = 14, height = 20f)
        Pill("Check again", wide = true) { check++ }
        TextButton("Mark reviewed") {
            if (!current()) return@TextButton
            app.ask("Finish reviewing?", "Your draft stays here. You can choose to post again. Posting twice can create a duplicate.",
                "Mark reviewed", no = "Cancel") {
                if (current()) {
                    val pass = live.actions.pass()
                    if (pass != null && live.actions.allowed(pass)) live.actions.go {
                        val reviewed = live.actions.checked(pass, reply.target, attempt)
                        if (live.actions.holds(pass)) app.tell(if (reviewed) "Reviewed. Your draft is still here." else "Couldn’t finish reviewing. Check again.")
                    }
                }
            }
        }
    }
}
