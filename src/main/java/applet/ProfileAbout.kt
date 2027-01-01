package applet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The numbers of a person and the communities they are found in. */
@Composable
fun PersonFacts(app: App, live: Live, name: String, person: Profile?, trophies: List<Trophy>?, moderates: List<Community>, active: List<String>, earned: suspend (Live) -> List<Trophy>?) = Column(Modifier.fillMaxWidth().background(colors.card)) {
    if (person != null) {
        Figure("Post karma", number(person.posts))
        Figure("Comment karma", number(person.comments))
        Figure("Joined", date(person.at))
    }
    if (trophies == null || trophies.isNotEmpty()) Way("Achievements", trophies?.size?.toString() ?: "Didn’t load") { app.open(AchievementsScreen(name, trophies, earned)) }
    if (moderates.isNotEmpty()) Eyebrow("Moderates")
    for (one in moderates) Haunt(app, live, one.name, one.icon, one.id, if (one.members > 0) counted(one.members, "member") else "")
    if (active.isNotEmpty()) Eyebrow("Active in")
    for (one in active) {
        val known = moderates.find { it.name.equals(one, true) } ?: live.mine.communities.find { it.name.equals(one, true) }
        Haunt(app, live, one, known?.icon.orEmpty(), known?.id, if (known != null && known.members > 0) counted(known.members, "member") else "")
    }
}

private fun number(value: Long) = java.text.NumberFormat.getIntegerInstance().format(value)

@Composable
fun Figure(name: String, value: String) = Row(Modifier.fillMaxWidth().ruled().heightIn(min = 46.dp).padding(horizontal = 16.dp, vertical = 8.dp).semantics(true) { }, verticalAlignment = Alignment.CenterVertically) {
    Label(name, Modifier.weight(1f), 15, weight = FontWeight.Medium)
    Label(value, size = 13, color = colors.quiet)
}

/** Joining needs the id of the community, so without an [id] the row only opens it. */
@Composable
private fun Haunt(app: App, live: Live, name: String, icon: String, id: String?, detail: String) {
    val large = largeText
    val join: @Composable (Modifier) -> Unit = { JoinButton(live, live.marks.community(name, id.orEmpty()), it, main = true) }
    ListRow({ app.open(CommunityScreen(name)) }, lead = { Avatar(icon, 40.dp, name = name, square = true) }, trail = if (id == null || large) null else ({ join(Modifier.padding(end = 8.dp)) })) {
        Label(joined("r/$name"), size = 15, weight = FontWeight.Medium, lines = 2)
        if (detail.isNotEmpty()) Label(detail, Modifier.padding(top = 1.dp), 13, colors.quiet, lines = if (large) 2 else 1)
        if (id != null && large) join(Modifier)
    }
}

/** What a person earned on Reddit, two in a row. It is null when that did not load, and [again] asks for it once more. */
class AchievementsScreen(private val name: String, won: List<Trophy>?, private val again: suspend (Live) -> List<Trophy>? = { null },
                         loadOnOpen: Boolean = false) : Screen {
    private var won by mutableStateOf(won)
    private var trying by mutableStateOf(loadOnOpen)
    override val key = "achievements:${name.lowercase()}"
    override val bare = true
    override val address = "/user/$name/achievements/"
    private val scroll = androidx.compose.foundation.ScrollState(0)

    @Composable
    override fun Draw(app: App, live: Live) = Page(app, "Achievements", scroll) {
        val proof = live.account.stand
        val visible = LocalFront.current.value && app.front && !app.away
        LaunchedEffect(trying, proof, visible) {
            if (!trying || proof == null || !visible) return@LaunchedEffect
            val result = again(live)
            if (app.live === live && live.account.stand == proof) {
                this@AchievementsScreen.won = result
                trying = false
            }
        }
        val won = won
        if (won == null) {
            if (trying) Bones(posts = false)
            else Failure("Achievements didn’t load", "Check your connection, then try again.", open = { app.reveal(address, "Achievements") }) {
                trying = true
            }
            return@Page
        }
        if (won.isEmpty()) Blank("Nothing unlocked yet", "Reddit gives these out as you post, comment and visit.", art = Art.ORBIT)
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            for ((row, pair) in won.chunked(2).withIndex()) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), Arrangement.spacedBy(12.dp)) {
                for ((side, one) in pair.withIndex()) Column(Modifier.weight(1f).fillMaxHeight().clip(colors.box).background(colors.page).border(1.dp, colors.edge, colors.box).semantics(true) { if (one.text.isNotEmpty()) stateDescription = one.text }) {
                    // Reddit gives a badge of 70 pixels, too small to fill the card, so it lies on a drawing.
                    Box(Modifier.fillMaxWidth().height(90.dp), Alignment.Center) {
                        Artwork(BEHIND[(row * 2 + side) % BEHIND.size], Modifier.fillMaxSize(), wide = true)
                        if (one.icon.isNotEmpty()) Picture(one.icon, 210, Modifier.size(56.dp), back = Color.Transparent)
                    }
                    Label(one.name, Modifier.padding(horizontal = 12.dp, vertical = 11.dp), 14, weight = FontWeight.Bold, lines = 3)
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
            Pill("See all on Reddit", Modifier.fillMaxWidth(), quiet = true, height = 46.dp, wide = true, glyph = Icons.Globe) { app.reveal(address, "Achievements") }
        }
    }

    override suspend fun top(app: App) = scroll.animateScrollTo(0, Motion.page())
}

private val BEHIND = listOf(Art.BLOOM, Art.WEAVE, Art.DUNES, Art.PEAK, Art.STILL, Art.ORBIT)
