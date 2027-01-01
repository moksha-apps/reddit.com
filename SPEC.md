# Reddit on Android

Read a feed, search a discussion or save a picture in the applet. For a supported one-line reply, choose **Post**, review the account and audience and confirm. Longer or formatted replies use **Open Reddit**. An unconfirmed reply keeps its draft.

Signed-in readers can vote, save or follow replies when Reddit supplies an exact, enabled control for that item. The applet checks the current state before a press and reads the result from Reddit again. A refusal stays beside the item until dismissed. If the applet confirms it could not select a bookmark option for a post, **Open this post on Reddit** takes you to that post. Returning checks the same account and post without repeating the action. **Check saved status** in the post or comment menu reads the current bookmark without changing it. When the result is unclear, check the item first. Acknowledging the result unlocks a new choice without sending anything. Private access requests and account settings still open Reddit. The [delivery checklist](TODO.md) lists each screen and flow, including proposed states that cannot occur in this build.

## Moving around

Home, Explore, Inbox and You each remember their own pages while the session lasts. Create opens over the current page. Select another tab to switch stacks. Tap the selected tab again to return to its first page. At the root, tap Home to scroll up, then again to refresh. Explore opens Search when already at the top.

Links within the applet can open Home, News, Popular, Explore, sorted community feeds, Inbox folders and the signed-in reader’s Saved list. Back returns to the page that held the link. Search links preserve the community, result type, order and time window where supported. A link to one comment opens that branch. A discussion link can select its own order without changing the default.

- Use the menu button to slide open Communities. The drawer lists favorites, custom feeds and joined communities, with links to the full lists, creation and Settings. Drag left, tap outside or use Back to close it. There is no edge gesture to open it.
- Scroll a list to move the bars out of the way. Pull down at the top to refresh. Near the end, lists with a continuation load more. A failed next page leaves earlier rows available. New replies can arrive above the first visible comment. The applet tries to keep that comment in place. Changing the query, sort or owner separates the results.
- New pages slide in, tabs fade and sheets rise over a dimmed page. A sheet marks the current choice where known. Scroll a long sheet to its top before dragging it down. Tap outside or press Back to dismiss it. A confirmation asks before a destructive choice. A brief notice can offer a follow-up such as Undo.
- Back closes the top question, sheet or drawer before leaving the page. A page can first close search or ask about unsaved work. Back from another tab's root returns to Home. At the Home root it leaves the applet. A Back gesture previews the return where supported. Cancelling restores the page. A covered screen cannot receive that gesture.
- Some pages, including full-screen media, take over the navigation area. Wider screens can use a side rail. The app follows Android's animation scale. Buttons remain available for actions that have swipe shortcuts.

## 1. Start, sign in and change accounts

On a clean first start the applet records the main browser profile. On later starts it reads the saved choice. If it finds existing data without a trustworthy choice, **Choose an account** appears even for a single profile. Selecting a profile starts the browser and account check. A saved choice alone cannot unlock private data.

Welcome explains where sign-in happens. Scroll for guest browsing, interests, theme, account choices and access to Reddit. Sign in on Reddit's own page, including any security prompts. Close the page to return. During startup or a switch, placeholder rows stand in for the feed. The applet hides private content immediately when it must check again, including after a site visit. An expired session returns to sign-in. Sign out opens Reddit, where the reader finishes logging out.

**Browse without an account** opens public reading. Guests can try Popular and News, explore interests, choose a suggested community or enter its name. Tap interests to select or remove them, or Skip to go back. The applet stores the selection locally. **Show me communities** sends the chosen topics to Reddit as a community search. Done returns to Home. The choices do not personalize For you. The separate Popular shortcuts use a fixed list. A restricted action asks the guest to sign in or keep reading. Signing in does not repeat the action.

Tap the Home avatar or Accounts to switch, add or reconnect a profile. A successful switch can offer Undo. An unfinished addition can continue or return to the previous profile. In Manage accounts, drag a handle or use Move up and Move down. Choose whether incoming links prompt for an account. Supported community, discussion and profile links can open with the current choice or another profile. Cancel leaves the original page alone.

A stalled browser can offer Restart browser, Reconnect, Open Reddit and Moksha Settings. A slow startup without a live browser shows recovery after eight seconds. A rate limit shows a wait only if Reddit supplies one. If the local data file is damaged, writes stop. **Start empty** first preserves the damaged file. If that fails, the applet leaves it alone.

The main profile stays on the phone. Removal requires an open, verified secondary profile and checks for other saved data. Confirm before losing local work and browser access. Interrupted removal has a recovery row. Unmatched data appears as a count and stays closed. The applet reads activity only for the open account.

## 2. Home, cards and sharing

Tap a feed name or swipe horizontally between feeds. Turning on row swipes disables feed paging by gesture. Home remembers the position of each loaded list.

| Feed | Behavior |
| --- | --- |
| For you | Reddit's recommended order. No sort picker. |
| Following | Reddit's order for subscriptions. An empty feed points to Explore. |
| Popular | Signed-in readers can sort. Region opens Reddit. Guests see up to 40 public posts whose title links and permalinks agree with their IDs. Sorting and further browsing open Reddit. |
| News | Discussions of the same article group together. Open the group to choose a discussion. There are no topic tabs. |
| Latest | Newest first. A divider marks where older posts begin when the previous visit falls within the list. Only Latest shows this divider. |

Popular when signed in and community lists offer Best, Hot, New, Top and Rising. Top adds an hour, day, week, month, year or all time. Where a view picker appears, choose Card for a large preview, Classic for a thumbnail or Compact for titles. A list can override the phone default.

Tap a card to open the post. Tap its comment count to start at the conversation. Scroll up to read the post. Tap a community, author, link, picture or embedded original to follow that item. Hold a card or tap its menu for options. Cards can show a recommendation, flair, age, score, comment count, prior visit, affiliation, ad label and posting restrictions. Hidden scores stay unnamed. Text, link previews, galleries, videos, polls and crossposts have different previews. Unknown warnings can hold a preview back. Reveal a spoiler or covered adult picture deliberately. An embedded original has its own warning check.

- Polls show available options, the selected choice and results when supplied. Voting opens Reddit. Archived discussions take no votes here. Locked and archived discussions close replies. Removed content can leave a notice or disappear on the next read.
- Vote, Save and Follow use the same checks in a list, search and the discussion. Tap a selected arrow to take the vote back. A saved item offers **See saved**. In Home, community Posts and custom feeds, **Hide on this phone** folds a card for the current list and sort. Tap **Undo** or **Show post** to restore it. Closing the list clears the local choice. Saved and History keep the post. **Hide on Reddit**, reply alerts, show fewer, mute, block and report open Reddit. Hiding an ad is local and offers Undo. Ad explanations and reports open Reddit. **Get help for the author** explains how to request support through the author's website profile.
- Share can copy a link, open Android sharing, start an eligible crosspost, copy embed code for a community post or preview a post image for export on supported Android versions. Copy text where offered. Android can show its own copy notice. The share sheet has no direct Chat recipient list.
- Optional row swipes apply to posts and comments. Set each direction to Upvote, Downvote, Save, Reply or Nothing. The initial choices are right for Upvote and left for Save. Drag past 76 dp for color and haptic feedback, then release on the same page and account. Pull back or cancel to leave the row unchanged. Votes and saves use the same checks as a tap.

## 3. Discussions, pictures, video and links

The post can appear before comments finish loading. Formatted text includes links, emphasis, quotes, lists, code, tables and concealed spoilers. Tap a spoiler to reveal it. The discussion distinguishes an empty conversation, failed comments and an unavailable post. A missing post does not establish who removed it. Try the comments or the original page where available.

Comment headers mark the author, moderators, administrators and pinned replies where known. Tap a header to fold or reopen a branch. A guide line folds its ancestor. Folded rows show a preview and hidden count. Hold the header for options. Deleted or removed comments can leave replies behind. **More replies** expands a known continuation. Retry a failed read or continue on Reddit. **Continue this thread** opens one conversation. **All comments** restores the wider discussion.

The gold jump button sits beside the comment field so it never covers a reply or the thread menu. Tap it for the next top-level comment or hold it for the previous one. At the end, the arrow turns up and takes you back to the start of the comments. Search matches loaded comments and authors. Clear the query to look for something else. Closing search returns to the comment you left where it is still loaded. Thread options filter to the post author, fold or expand replies, reload and check the post’s follow control. Set automatic folding for AutoModerator in Preferences.

Order comments by Best, Top, New, Controversial, Old, Q&A or Live. The last conversation stays visible until the selected order is ready. A failed refresh keeps the previous comments. **Retry** repeats the chosen order and reloads the post when the original request included it. Live checks every 30 seconds while a full discussion is visible near the top and no other comments are loading. It pauses away from the top, in a single conversation or when hidden. A failed read needs recovery. There is no live audience count.

Reply opens a local editor when allowed. For a plain comment on one line, tap **Post** to check the account, audience and wording. **Keep editing** cancels. Confirm **Post** to save the draft and use the exact comment editor on Reddit. The result needs a newly assigned ID, the matching parent, author and text. **View** opens that comment.

The applet can send up to 2,000 characters of plain text to a discussion with a matching community and author. Formatting, line breaks and longer drafts still use **Open Reddit**. A missing editor offers **Copy and open Reddit**. If the result is unclear, **Review** checks your visible replies to the original post or comment. A partial list can miss a new reply. **Mark reviewed** keeps the draft and allows a separate new submission. Checking or dismissing a notice never posts.

Tap the arrows to vote. Comment options include copying, sharing, the author's profile, saving and following replies. Changing reply notices, reporting and deleting your own comment open Reddit. Editing can start locally if the full text is available. Truncated text opens the website for editing. Post titles cannot be edited.

### Media viewer

Pictures expand into a full-screen viewer with a dark `#231a1d` surround. Tap once to hide or restore controls. Double-tap to zoom in or reset, pinch up to four times and pan while enlarged. Swipe sideways through a gallery or pick a thumbnail. Drag vertically to dismiss, or use Close or Back. A short drag settles back. Options apply to the settled picture and can open the original, copy its link, share or save to the phone. A changed selection can cancel a save.

Swipe vertically through available videos. Pull down on the first to dismiss. Tap to restore controls or toggle playback. Tap or drag the timeline to seek. Settings offer speed, looping, captions and automatic or available quality choices. A failed video offers retry. A stream without a downloadable file cannot be saved. Android exports are separate from cached previews and kept feeds. Leaving the applet or losing proof stops unfinished work. Cleanup can finish later. A save already handed to Android can still complete without a notice.

Autoplay starts off. Even when enabled, video starts muted. Turn sound on for the stationary video in front. The applet allows eight seconds for playback to show evidence of startup. Separate audio waits for evidence of a moving picture. Player progress cannot prove that the current frame is visible or that sound reached the listener. This deadline does not cut off a quiet passage in an established session. Moving between videos, opening a sheet, losing focus or leaving stops sound. Returning requires another press.

The picture and video viewers open a discussion separately. Links can ask for confirmation, then use an isolated page or the reader's browser. Cancelling the prompt keeps the original list.

### Read a linked article

On a supported in-app page, the post stays at the bottom with its vote, comments, save and share controls. Tap the title or comment count, or pull the handle or title up, to read the discussion over the article. Fold branches, sort comments and open the menu as in the full discussion. Back closes the menu first, then collapses the discussion. Scrolling the article tucks the post down to its title. Tap the title to restore the controls. Search and writing move to the full applet before opening the keyboard.

The page menu can share the current web address, copy it or open it in a browser. The post share button always uses the original discussion. **Prefer Reader view** in Settings opens the article text first where available. **Show the discussion after an article** opens its thread on return if the source and account still match. Older providers can show only the return header. A page that fails to load can offer the browser. Unsupported in-app browsing points to Moksha Settings.

## 4. Explore and search

Explore lists topics and community groups. Choose a topic, go back to all topics, pick interests or search by name. Empty suggestions offer another topic or search. Use Join from a suggestion, a topic or a community page. The same membership button follows the account across lists. Reddit Answers opens the website for questions, progress, follow-ups and history.

Search distinguishes typing from submitting. Local recent terms and up to three matching joined communities can appear from the first letter. Outside community scope, ordinary input of two or more characters can go to Reddit after a pause for up to eight community suggestions. Each edit cancels older suggestions and removes stale targets immediately. A refusal or rate limit stops further suggestions for that screen and account proof. A connection failure offers Retry. Direct community and profile suggestions can open the named destination. Tap a phrase or the keyboard Search key to run a search. Remove one recent term or confirm clearing the list. Community searches have separate recents.

- All-Reddit results have Posts, Communities, Comments, Media and People. Community scope limits results to Posts, Comments and Media. Remove its chip to broaden the search. Flair shortcuts and profile author searches prefill a query.
- Posts and Media support Relevance, Hot, Top, New and Most comments. Comments omit Hot and Most comments. Ranked results have time filters. Media uses a grid. A comment can link to its conversation and parent post. Inconsistent links produce a separate row that flags the uncertainty.
- Empty results can widen the time range or scope. A refused guest search offers the same search on Reddit and a separate retry. Back from the website restores the search. Trending, spelling correction and phrase prediction are unavailable.

## 5. Communities and custom feeds

The community header shows available artwork, description, membership and counts. Weekly visitors, members and current activity mean different things. Posts supports sorting and a view choice. Highlights shows pinned posts. Media and flair filters use loaded posts. **Search all posts** requests a wider search. Empty tabs explain whether there are no posts, pictures, pins, pages or matches. An eligible empty community can offer the first post.

About shows the description, available statistics, rules, moderator information and contact options. Wiki lists pages and opens their text. Missing rules can be read on Reddit. Moderator roles depend on what Reddit supplies. User flair opens Reddit. Bookmarks and related communities have no separate verified lists.

Join checks the current account, community ID and membership before using Reddit's matching control. Tap Joined or choose Leave in the menu to review a departure. Cancel leaves membership alone. A fresh response for the same account updates the header and drawer. Undo starts a separate request. If the result is unclear, Check reads it without another press. Restricted access or a missing control can offer the community on Reddit.

Favorites, mute, notification levels, custom feed membership and moderator tools open the relevant website destination. Notification choices include all new posts, popular posts and off. Message mods starts a draft with a warning that all moderators can read it. Private access requests have their own draft. Consent for adult or quarantined communities happens on Reddit. Check access again after returning. Banned, missing, private, restricted and Premium-only pages can present distinct explanations. An ambiguous refusal cannot establish which restriction applies.

Filter the full joined list by name or pull to refresh. Empty lists lead to discovery. Open a custom feed to read, sort by Hot, New, Rising or Top, change the view or share its link. Create, edit, copy, delete and changes to the included communities or profiles happen on Reddit. The list cannot reliably show privacy or reconstruct all members from recent posts.

## 6. Create, edit and keep drafts

Create starts with the current community when available. **Post to** opens a sheet above the draft. The search field keeps its place as matching communities arrive. Pick your profile, a joined community or a search result. Some restrictions appear only after selection. Choose text, pictures, video, link or a local poll. A crosspost keeps the original as its source. The title counter uses the form's limit or 300 characters. Missing text, files, required flair or an invalid address can stop progress.

- The writing toolbar offers Markdown emphasis, strike, code, quotes, lists and links. Select words or insert at the cursor. A link needs a valid address. The handoff copies text. Reddit controls its final rendering.
- Pick up to 16 pictures or one video with Android. Hold and drag pictures into order or use move controls. Tap a picture to save a caption, description and optional link. Discarding unsaved caption edits leaves the saved notes alone. The draft keeps notes and file counts. Pick the files again after reopening and on Reddit.
- Polls start with two choices and three days. Add up to six choices and choose one to seven days. Keep or copy the poll. The mobile form has no verified poll submission path.
- Check flair, adult, spoiler, brand affiliation and reply preferences. A first-post reminder can show community rules. If they fail to load, read them on Reddit or continue without them where offered. Choose tags again on the site. The applet does not upload, track publishing progress or confirm moderation approval.

Editors wait for stored work before accepting changes. They save drafts locally. **Open Reddit** first checks that the draft saved and still belongs to the same page and owner. It copies the words for pasting and opens the destination. A failed save or intervening change can keep the editor open. Check Reddit before repeating any uncertain submission.

Back from changed work offers keeping, discarding or returning to the editor. Discard can erase an existing draft. Open **Drafts** from Create to resume posts and messages. A reply with its destination intact reopens directly. Older or ambiguous replies offer available context and copying. Edits and crossposts can lead back to the discussion. Damaged entries can offer raw text recovery. Select one or several drafts and confirm deletion. A draft that changed during deletion stays.

## 7. Inbox and alerts

Guests see a sign-in prompt. Notifications group activity into Today and Earlier and link to its source. Hide an item locally with Undo or open Reddit for category controls and Mark all as read. An empty inbox points to Explore. Messages has All messages, Unread and Sent. A discussion reply opens the thread. Other rows open an exchange, retaining the known message if the rest fails. Retry or open Reddit for reply, deletion, marking unread, reporting and blocking.

New message collects a recipient, subject up to 100 characters and body up to 10,000. A community access request allows 500 characters. The applet keeps these drafts separately and hands sending to Reddit. Chat opens Reddit for requests, conversations, attachments and management. The site decides who can receive a message.

The Inbox number and phone notifications start off. With alerts enabled, the active verified profile checks for activity roughly once a minute while open. Opening Inbox clears the local count. It does not mark the website's notifications read. Other profiles and guests have no live count. Android permission controls delivery. Alerts show a generic profile label and activity message, omit the contents and request secret lock-screen visibility. A valid tap opens Inbox for the matching profile. Quiet hours use phone time, can cross midnight and cover the whole day when both times match. There is no background reply action.

## 8. You, profiles and history

Guests see sign-in, Accounts, Opened on this phone and Theme. Signed-in readers see their profile and Settings. The detail lines and Achievements row keep their space while loading so the tabs remain in place. Tap your name to read your full display name, bio and statistics. Opening Achievements early waits for the trophy list. Overview, Posts and Comments show available activity. Profile posts sort by Hot, New or Top. The owner also has Saved, History, Hidden, Upvoted and Downvoted. Saved and both vote lists use Classic. Reddit history uses Compact. Filter Saved by posts or comments. Use the bookmark beside a saved comment or post to request removal. A confirmed removal hides the row, and a changed bookmark refreshes Saved when it is visible. Open the discussion to take back a vote where supported. Unhide opens Reddit.

**Save on this phone** in a post’s menu keeps a link for the current signed-in account. In **You**, choose **Saved** and then **This phone**. The list works even if Reddit’s Saved request fails. Tap a row to open the discussion online. Back returns to the same list. Use **Remove from this phone** and confirm to remove the local link. Neither action changes Reddit’s bookmark. The list holds up to 100 posts and never drops an older link to make room. A damaged list stays untouched. Clearing History keeps these links. Removing the account from this phone clears them.

History defaults to this phone and can switch to Reddit's list. The local list keeps up to 100 distinct discussions whose post became readable in front. Recent, Oldest and Community reorder it. Counts are snapshots and older entries can lack them. Warning titles use generic labels. The arrow opens the post without voting. Remove one entry, clear the list or pause recording without changing Reddit's history. An unreadable history is protected against replacement.

Another profile adds About, with available biography, karma, moderated communities and activity inferred from loaded rows. Achievements uses trophy titles and local illustrations. Retry a failed read or see the full page on Reddit. Search the author's posts, copy the profile link or start a message. Follow, Chat where available, block, unblock and report open Reddit. Blocked, suspended, missing and inaccessible profiles have limited views. Hidden activity can look like an empty list. Profile editing, artwork and social links finish on Reddit.

## 9. Settings and storage

Settings separates local choices from Reddit values. A missing value stays unknown. Failed reads offer retry. A website change can prompt a reread on return.

| Scope | Choices |
| --- | --- |
| Phone | Moksha theme by default, Classic Light or Classic Dark, default density, three text sizes, picture loading and mobile data, adult picture covers, muted autoplay and its network limit, row gestures |
| Current local profile | Opening feed, list view overrides, hidden words and phrases, history, default comment order, AutoModerator folding, jump button, outside links, activity alerts and quiet hours |
| Reddit | Account and security, email, gender, feed location, connected apps, data requests, deletion, profile visibility, followers, discoverability, partner ads and sensitive topics, recommendations, mature content, translation, languages, styling, playback, animation, editor and link preferences, notification categories, chat eligibility, presence, blocked people and muted communities |

Choose Reddit's comment order or a regular sort as the default. Live is a per-thread choice. Add or remove hidden words locally. A failed list read warns that filtering is unavailable. Blocked and muted lists support browsing and opening the relevant website controls. Help and about links to help, policy, version information, Android app info, licenses, Moksha Settings and the original page. There is no automatic update check. The applet's own interface is English.

### Keeping feeds for offline reading

Storage separates media from feed text. Choose **Feeds for offline reading** and a feed, then Download or Update. Guests have Popular and News. Signed-in readers have all five Home feeds. Popular uses Best. The applet shows progress, Cancel, the result and the stored date and size. One download or cleanup runs at a time. Keep the applet open on an unmetered connection with the same owner.

1. The applet reads up to eight listing parts and considers up to 30 distinct non-promoted candidates to keep at most 20 posts. Signed-in feed order can reflect the account. Each candidate gets a separate read without credentials.
2. Gates, restricted communities, adult material, ads, removed posts, crossposts and ambiguous answers can exclude a post. A known spoiler remains covered. The reader treats absent warning flags on complete posts as negative. Only ordinary links have confirmed that convention. Large bodies can be shortened or omitted.
3. A copy holds text, counts and available stills. It can include an icon, up to three gallery pictures, one link preview or a video poster. It excludes playable video, inline media and discussions. Each picture has a 2 MiB limit. The run reads at most 8,000,000 bytes of picture payload, including failed attempts. Network overhead and buffering are outside this count. Each write checks for 64 MiB left free.
4. A failed list, rate limit, cancellation or interrupted connection can stop the run. The result separates posts left out from posts that could not be checked, and pictures over budget from failed loads. An incomplete list cannot replace a readable copy. Fewer posts always preserve it. Fewer pictures preserve it when a post could not be checked or a picture failed. With equal post counts, size omissions alone can replace more pictures with fewer. A genuinely shorter feed requires Clear before Download.

A copy is a fallback. The applet tries the live feed first. A failed first-page read can show dated rows if the failure is neither an access gate nor an HTTP 4xx response. Existing live rows usually take precedence. Guest Popular has a separate fallback path. Storage has no direct preview. The displayed age is a snapshot. Signing out can leave hidden files on the phone. Account copies stay hidden without current proof, including after an offline cold start.

Expand long text, reveal a spoiler or scroll a gallery within a kept card. Missing pictures stay missing and links in the body are plain text. Only Share and Open on Reddit leave the card. Clear one feed or all kept feeds for this owner. Rows already on screen can remain until reload. **Clear downloaded media** clears shared previews and this owner's kept pictures while retaining feed text, drafts, accounts and Android exports.
