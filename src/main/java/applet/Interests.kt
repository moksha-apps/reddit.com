package applet

import androidx.compose.runtime.Composable

/** Topic choices use Reddit search. Joining always requires a separate tap. */
@Composable
fun Interests(app: App, live: Live) {
    SheetTitle("Pick interests")
    val selected = live.data.list("interests")
    for (topic in listOf("Art", "Books", "Cooking", "Gaming", "Music", "Nature", "Science", "Sports", "Technology", "Travel")) {
        SheetRow(topic, if (topic in selected) Icons.Check else Icons.Plus) {
            live.data.save("interests", if (topic in selected) selected - topic else selected + topic)
        }
    }
    if (selected.isNotEmpty()) SheetRow("See suggested communities", Icons.Communities) {
        app.open(SearchScreen(selected.joinToString(" OR "), initial = Find.COMMUNITIES))
    }
}
