# Reddit applet code review

Problem ID: reddit-applet  
Problem: Build a new Reddit applet from scratch on the Moksha platform  
Spirit animal: 🦝 Raccoon

I found 5 high, 10 medium and 2 low severity issues. The first five can expose private data, send an action under the wrong account, falsely confirm a reply, lose text or cause a duplicate. I would fix those before using the applet with personal accounts.

## High

### H1. The previous account remains visible after sign-out

`MainActivity.kt:72-76,92-99`, `App.kt:213-220`, `Account.kt:79-82`, `Shell.kt:33-35,71-81`

Open Me, choose Sign out, log out on the website and close it with the connection offline. The activity brings the reader forward. The action website branch returns before covering it. The account check runs asynchronously and exits on a failed read, leaving the old Me screen, Inbox and other tabs available. Main proof loss also leaves the phase at READY. Even the existing visual cover leaves the underlying accessibility nodes and toast available.

Hide private content, semantics and input as soon as proof is lost or the website opens. Keep them hidden until a fresh session check and document proof agree. On failure show Retry. On a different owner or guest result clear the old state before showing pages.

### H2. A queued write can acquire a different owner

`Actions.kt:77-95,156-161,196-199`, `Community.kt:247-253`, `Marks.kt:154-157`, `App.kt:247-261`, `src/page/module.ts:20-22`

Queue Create custom feed behind a slow main action, leave the form and change accounts before the queued operation prepares its control. The job runs in the activity scope. Forgetting the account cancels only the jobs in `wishes`. The lane reads the owner inside the lock, discards that value and reads it again at submission. If the new account has been verified, the page guard receives that new ID and can authorize creation with the previous reader's feed name.

Capture the owner and proof generation at the tap. Cancel queued work on owner loss, check the captured identity after every wait and pass that identity to the page. Ignore late UI callbacks for retired owners.

### H3. A failed comment can appear as published

`src/page/areas/reading.ts:126,176-191`, `src/page/stage.ts:153-180`, `Compose.kt:88-98`

Give the comment request an HTTP 200 HTML response with a validation message and no new comment. The path matches, the target check is empty and there is no GraphQL operation to validate. The page records acceptance before extracting the ID. Kotlin invents a `t1_new` ID, inserts the comment, drops the draft and announces success. A response for a different parent also passes the path check.

Require the expected post and parent and a real returned comment with a matching author and body before recording acceptance. Keep the draft and show an unresolved result if the reply is ambiguous. Remove the invented ID.

### H4. An uncertain send loses its duplicate protection

`Actions.kt:156-175,182-191`, `Compose.kt:48,81-100`, `runtime/host/src/receipts.rs:149-164,204-213`

Let Reddit accept a reply and lose the response. The app calls `markReviewed` even for an uncertain result, before the answer wait ends. The host then removes the outstanding grant that blocks a new submission for the same resource. Once the wait ends, the composer enables Send again with the same text. A second tap gets fresh IDs and can publish twice. Restart recovery also closes the journal entry even if review fails. Recovery itself does not send the request again.

Keep uncertain entries and disable another send for that draft until an independent read or an explicit review settles it. Consume the receipt only then. Keep the journal entry if consumption fails.

### H5. Editing a shortened post can delete its ending

`src/page/rich.ts:98-107`, `PostCard.kt:316`, `Compose.kt:112-133,147-165`, `src/page/stage.ts:75-79`

Use a plain post with a 20,000-character first paragraph and a 17,000-character second paragraph. The projection keeps only the first paragraph and sets `cut`. Both the thread editor and the editor that fetches the post discard that flag. Change one word and save. Preparation empties the real editor and replaces the full text with the edited first paragraph. The rich text warning does not apply.

Pass completeness into the editor and check it on the fetch path too. When incomplete, open the original editor on Reddit or obtain the full body before enabling Save. Apply the same guard to shortened comments at `Thread.kt:324`.

## Medium

### M1. Guest searches become a signed-in account's history

`Discover.kt:104-110,158-170`, `Mine.kt:96-114`, `Account.kt:55-56,105-110,139-142`

Search as a guest, sign in through Me, then search again. The guest has no previous `self`, so the account transition skips the app's cleanup. Nonempty guest words prevent the signed-in history from loading. The next search writes the combined list under the new account and can replace its earlier history.

Clear guest state on entry to a proven account and load that owner's history before merging new searches. Keep guest searches in a separate in-memory list.

### M2. A stale button can falsely confirm a reversal

`src/page/stage.ts:70-82,103-106`, `Actions.kt:61-66,91`, `Marks.kt:92-95`

Save a post and immediately undo it. After the first save succeeds, let all five card reads still show Save. The last read contradicts the recent receipt, but the loop ends and publishes `already`. No removal was sent. The app announces removal while the post remains saved.

If the last read still conflicts with the receipt, report uncertainty and reconcile with a fresh read. Do not treat exhausted retries as confirmation.

### M3. An absent Unblock button counts as success

`src/page/areas/settings.ts:31-38`, `src/page/areas/profiles.ts:18-22`, `src/page/stage.ts:82`, `Marks.kt:137-141`

Choose Unblock for a person whose entry takes longer than 1.5 seconds to appear. The timeout returns a null target, which means `already`. The app announces the person is unblocked without pressing Save.

Return a preparation failure on timeout. Only report an existing unblocked state when an authoritative read establishes it.

### M4. A closed poll can show a vote that was never sent

`src/page/areas/reading.ts:139-150`, `Marks.kt:169-179`, `PostCard.kt:252-272`

Keep an open poll on screen until it closes, then vote. A fresh card with no radio buttons returns `already` for any option. If the follow-up read fails or still shows choices, Kotlin adds one to the total and labels the selected option as the reader's vote. No click took place.

Distinguish a closed poll from a confirmed selection. Use the returned result or show that voting is unavailable. Never invent a choice or increment the total without evidence.

### M5. Non-ASCII threads can silently lose comments

`src/page/read.ts:18-32`, `Site.kt:59-63,77-83`, `sdk/page/src/feed.ts:122-131,260-272`

A thread with 100 comments of 800 Chinese characters each fits the applet's estimated size but already needs 240,000 UTF-8 bytes for the text alone. The SDK trims the end at 200,000 bytes. The applet made no continuation for those rows and accepts the shortened result as complete. An individual oversized first row can also produce successive empty `rest:` pages without advancing.

Measure the encoded header and wrapped rows in UTF-8. Split before the SDK limit and split or reject an oversized row explicitly. Require each continuation to advance.

### M6. The new SDK callback logs private keys through errors

`sdk/page/src/feed.ts:114,134-138,162-176,221-229`

Use a keyed loader with a search term in the key and publish two records with the same record key. The SDK builds an exception containing the full feed key. The new failure handler logs the raw exception and forwards its message to watchers. The same happens for an oversized value. The feed name alone in the log prefix does not protect the key.

Use a key-free label in SDK errors and log only the feed name and a safe failure code. Keep arbitrary exception text out of diagnostics and watcher errors.

### M7. Old replies can replace the next page after a sort change

`src/page/areas/reading.ts:58-60`, `Thread.kt:65-68,99-114,227`

Request more top-level comments, switch sort and let the new list finish first. If both sorts put the top-level placeholder at the same row index, both placeholders have the same ID. The earlier request runs outside the job canceled by the sort change. It removes the new placeholder and inserts replies from the old order. Leaving the thread also keeps these requests alive.

Cancel expansion jobs on reload and close. Validate the thread generation and original cursor before replacing a placeholder. Tie the initial load to the same screen lifetime.

### M8. A full-screen video stays on the loading indicator after return

`MainActivity.kt:115-127`, `Playback.kt:71-90`, `Viewer.kt:125-137`, `Reels.kt:35-44`

Background a playing full-screen video and return with the same activity and account. Stop clears the current video ID. The viewer remains composed, so its one-time effect never requests the video again. The list cannot take over while the viewer holds playback. The viewer shows a poster and spinner without a retry button.

Observe foreground and proof restoration in the viewer. Request the same video at its saved position once it is eligible again and preserve the reader's pause choice.

### M9. A delayed custom feed result closes the wrong screen

`Community.kt:237-254`, `App.kt:147-153,170-175`

Tap Create, press Back while the request is pending and open another screen. The creation job survives the form and calls `app.leave()` on success. It pops the new screen or switches tabs.

Only leave when the originating form is still on top, as the reply composer does. Keep the completion message independent of navigation.

### M10. Previews reveal hidden spoiler text

`src/page/rich.ts:111-121`, `Thread.kt:258,274`, `RichText.kt:92-97`

Put two different inline spoilers in one paragraph. The card replaces only the first spoiler. Collapse a comment that starts with a spoiler or open Reply and the plain preview exposes the hidden words, including to a screen reader.

Build previews from the marked spans and replace every hidden range before rendering. Keep the full text for the deliberate reveal action.

## Low

### L1. Links to discussions on a user profile open the comment list

`Routes.kt:24-27`, `Profile.kt:16-18`

Open a path shaped like `/user/example/comments/abc/title/`. The profile tab check matches `comments` before the thread branch runs. The post and comment IDs are lost.

Match the longer thread route first and restrict the profile tab branch to exact tab paths.

### L2. Voting turns a hidden score into a made-up number

`src/page/posts.ts:94`, `Marks.kt:86-89`, `PostCard.kt:109-115`

Upvote a post with no score attribute. It starts at zero, and the first tap makes the UI show 1 even though accessibility still says the score is hidden.

Keep the hidden label until Reddit provides a score. Show the selected arrow independently.

## Scope and checks

I reviewed the whole applet on `main` at `19ffc17835b445c0a4b0c95831aff3c7cb4c79b8`. Kotlin paths above are under `android/src/main/java/applet/`. The platform review covers only the keyed feed change on `feat/reddit-applet` between `c34198f848605213718dd6ccd223e1e07862b982` and `b02d239765fa8e025ea71c0f14fc523decaeb322`. Other runtime references explain existing behavior.

I traced the code with the inputs described above. Live response shapes and timing are unproven. I used no device, browser or live Reddit requests. All 262 platform tests passed. The applet TypeScript check failed in imported contracts and page SDK sources. It reported no applet source errors.

## What became of the findings

All 17 were fixed. [What was checked](acceptance.md#after-the-code-review) says which fixes were seen working on the emulator.

| Finding | Fix |
| --- | --- |
| H1 | The content, its accessibility nodes and its messages go as soon as the website opens or proof is lost. They return after a fresh check of the account |
| H2 | A write takes its owner at the tap. The owner is checked after every wait and sent to the page |
| H3 | A comment counts only when the reply names the expected post and parent and holds the new comment. The made-up ID is gone |
| H4 | A send without an answer stays in the journal and blocks the next one until the reader says that they looked. This also holds after a restart |
| H5 | A shortened post or comment cannot be edited in the applet. It offers the editor on Reddit |
| M1 | Searches made as a guest stay apart from an account's history |
| M2 | A page that still contradicts the last accepted write is reported as slow and not as done |
| M3 | Unblock asks Reddit whether the person is blocked when the button does not appear |
| M4 | A closed poll is reported as closed, and no vote is added |
| M5 | Rows are measured in UTF-8, and a thread is split before the SDK's limit |
| M6 | Errors and logs in the page SDK no longer hold keys or page text |
| M7 | Requests for more replies end with the thread or its sort order |
| M8 | The viewer asks for its video again after the applet returns |
| M9 | The form closes only when it is still on top |
| M10 | Previews cover every spoiler |
| L1 | The longer thread address is matched first |
| L2 | A hidden score stays hidden after a vote |

The checks on the emulator found more, which were fixed as well: moves made with the Navigation API, a video file that Android refuses, text over the host's limit, one very long paragraph, a finished post that blocked the next one, spoilers in a comment just sent and the comment count after sending.
