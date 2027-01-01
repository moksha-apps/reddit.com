package applet

/** The community name is for display. The account, community ID and requested direction bind each change. */
internal class Memberships(private val app: App, private val live: Live) {
    private fun key(id: String) = Actions.target("membership", id)
    fun unresolved(tie: Tie) = live.actions.doubt(key(tie.id)) != null

    fun change(tie: Tie, join: Boolean, checkOnly: Boolean = false) {
        app.hide()
        val name = communityName(tie.name) ?: return app.tell("Open the community to check its name.")
        if (tie.pending || live.marks.community(name) !== tie) return
        app.member(if (join) "join r/$name" else "leave r/$name") {
            val first = live.actions.pass() ?: return@member app.tell("Reddit is checking the current account.")
            val page = app.visits.top
            val expected = tie.id
            val reviewing = checkOnly || unresolved(tie)
            fun begin() {
                if (app.live !== live || app.visits.top !== page || !live.actions.holds(first) || tie.pending ||
                    live.marks.community(name) !== tie || expected != tie.id) return
                val pass = live.actions.pass()?.takeIf(live.actions::allowed)
                    ?: return app.tell("Check the community again before changing membership.")
                if (!live.actions.ready) {
                    live.actions.recover()
                    return app.tell("Check earlier changes before changing membership.")
                }
                tie.pending = true
                live.actions.go {
                    try { confirm(pass, tie, name, join, reviewing) } finally { tie.pending = false }
                }
            }
            if (join || reviewing) begin()
            else app.ask("Leave r/$name?", "Its posts stop showing in Following. You can join again at any time.",
                "Leave", danger = true, run = ::begin)
        }
    }

    private suspend fun confirm(pass: Pass, tie: Tie, name: String, join: Boolean, reviewing: Boolean) {
        val id = tie.id
        fun current() = live.actions.allowed(pass) && live.marks.community(name) === tie
        fun timeout() {
            if (!live.actions.visible(pass) || live.marks.community(name) !== tie) return
            app.tell(if (reviewing || unresolved(tie)) "The membership check timed out. Your earlier change still needs review."
                else "The membership check timed out. Nothing was sent.")
        }
        val answer = live.actions.check(pass) {
            live.reader.read("community", "name" to name, "fresh" to true, wanted = ::current)
        } ?: return timeout()
        if (!current()) return timeout()
        val about = answer.rows.singleOrNull() as? About
        if (!answer.good || about == null || !about.name.equals(name, true) || !COMMUNITY_ID.matches(about.id) ||
            id.isNotEmpty() && id != about.id || tie.id.isNotEmpty() && tie.id != about.id || about.joined == null) {
            app.tell("Couldn’t check membership in r/$name.", "View community") { app.open(CommunityScreen(name)) }
            return
        }
        val target = key(about.id)
        val path = "/r/${about.name}/"
        tie.id = about.id
        val attempt = live.actions.doubt(target)
        if (attempt != null) {
            val review = live.actions.check(pass) {
                live.reader.read("standing", "action" to "membership", "id" to about.id, "path" to path, wanted = ::current)
            } ?: return timeout()
            if (!current()) return timeout()
            if (live.actions.doubt(target) != attempt) return
            val state = review.head.optJSONObject("standing")
            if (!review.good || state?.optString("owner") != pass.owner || state.optString("id") != about.id ||
                state.optString("path") != path || state.optString("kind") != "membership" ||
                state.optInt("value", -1) != if (about.joined) 1 else 0) {
                app.tell("Reddit didn’t confirm your membership. Nothing was sent.")
                return
            }
            record(tie, about, about.joined)
            val status = if (about.joined) "You’re a member of r/$name." else "You’re not a member of r/$name."
            app.ask("Review membership?", "$status The earlier change wasn’t confirmed. Mark it reviewed to allow another change.",
                "Mark reviewed", no = "Keep pending") {
                live.actions.go {
                    if (live.actions.checked(pass, target, attempt)) app.tell("Marked as reviewed")
                    else app.tell("Couldn’t finish reviewing. Check again.")
                }
            }
            return
        }
        if (reviewing) return
        if (about.joined == join) {
            record(tie, about, join)
            app.tell(if (join) "You already joined r/$name." else "You’re no longer a member of r/$name.")
            return
        }
        if (about.quarantine || about.nsfw || about.banned || about.type !in setOf("public", "restricted")) {
            app.tell("Check this community’s access rules on Reddit.", "Open Reddit") { live.marks.place(name, "check access", "r/$name") }
            return
        }
        val to = if (join) 1 else 0
        val result = live.actions.press(pass, Change("membership", 1 - to, to), about.id, path)
        if (!live.actions.holds(pass) || live.marks.community(name) !== tie || tie.id != about.id) return
        // Only the fresh account-specific membership read can establish that the change worked.
        if (result.outcome == Outcome.DONE) record(tie, about, join)
        if (!live.actions.visible(pass)) return
        when (result.outcome) {
            Outcome.EXPIRED -> timeout()
            Outcome.DONE -> app.tell(if (join) "Joined r/$name" else "Left r/$name", "Undo") {
                if (live.actions.holds(pass) && tie.joined == join && tie.id == about.id) change(tie, !join)
            }
            Outcome.UNSURE, Outcome.HELD -> app.tell("Membership wasn’t confirmed.", "Check again") {
                if (unresolved(tie)) change(tie, join, checkOnly = true)
            }
            Outcome.CHANGED, Outcome.SAME -> app.tell("Membership changed on Reddit. Check the community again.")
            Outcome.ABSENT, Outcome.FAILED -> {
                val reason = result.message.ifBlank { "Reddit didn’t offer a matching membership control." }
                app.tell(reason, "Open Reddit") { live.marks.place(name, "change membership", "r/$name") }
            }
        }
    }

    private fun record(tie: Tie, about: About, joined: Boolean) {
        live.mine.membership(about, joined)
        tie.take(joined, if (joined) about.favorite else false, about.muted, level = if (joined) about.level else "")
    }
}
