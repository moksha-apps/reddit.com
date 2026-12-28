package applet

import androidx.compose.runtime.Composable

// These are navigation shortcuts, independent of Reddit's current rankings or availability.
val interestLinks = linkedMapOf(
    "Art" to "Art", "Books" to "books", "Cooking" to "Cooking", "Gaming" to "gaming",
    "Music" to "Music", "Nature" to "nature", "Science" to "science", "Sports" to "sports",
    "Technology" to "technology", "Travel" to "travel",
)

/** Topic choices use Reddit search. Joining always requires a separate tap. */
@Composable
fun Interests(app: App, live: Live) {
    SheetTitle("Pick interests")
    val selected = live.data.list("interests")
    if (live.account.phase == Phase.GUEST && selected.isNotEmpty()) {
        SheetRow("Browse selected topics", Icons.Communities) {
            app.show { CommunityShortcuts(app, live, selected) }
        }
    }
    for (topic in interestLinks.keys) {
        SheetRow(topic, if (topic in selected) Icons.Check else Icons.Plus) {
            live.data.save("interests", if (topic in selected) selected - topic else selected + topic)
        }
    }
    if (selected.isNotEmpty()) SheetRow("See suggested communities", Icons.Communities) {
        app.open(SearchScreen(selected.joinToString(" OR "), initial = Find.COMMUNITIES))
    }
}
