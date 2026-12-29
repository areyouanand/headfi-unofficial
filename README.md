# Head-Fi for Android (Unofficial)

[![Head-Fi for Android v2.3.0 by areyouanand, showing a headphone discussion in the native reader](docs/showcase/head-fi-forum-banner.jpg)](docs/showcase/01-head-fi.jpg)

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Release](https://img.shields.io/github/v/release/areyouanand/headfi-unofficial?label=APK%20release)](https://github.com/areyouanand/headfi-unofficial/releases/latest)

Read [Head-Fi](https://www.head-fi.org/) discussions, quote members across pages, browse Classifieds and send messages from a native Android app. Switch to the full website with the same sign-in whenever you need it.

**[Download the latest APK](https://github.com/areyouanand/headfi-unofficial/releases/latest)** · Android 8.0 or newer · [Signing notes](#about-the-committed-signing-key)

Developed by [areyouanand](https://github.com/areyouanand). Open **Profile → Settings → About Head-Fi** to see your installed build or check for updates.

> This free, open-source Android client is independent of Head-Fi.org. Head-Fi.org and its staff do not sponsor or endorse it. The Head-Fi name and logo belong to their respective owners. Use at your own risk.

## Inside the app

<p align="center">
  <a href="docs/showcase/02-reading.jpg"><img src="docs/showcase/02-reading.jpg" alt="The same headphone discussion in the light and dark themes" width="49%"></a>
  <a href="docs/showcase/03-replies.jpg"><img src="docs/showcase/03-replies.jpg" alt="A reply quoting two members, with autosave and rich-text formatting controls" width="49%"></a>
</p>
<p align="center">
  <a href="docs/showcase/04-classifieds.jpg"><img src="docs/showcase/04-classifieds.jpg" alt="Headphone and DAC listings in Classifieds beside a group conversation" width="49%"></a>
  <a href="docs/showcase/05-polls.jpg"><img src="docs/showcase/05-polls.jpg" alt="Poll results with vote percentages and the post reaction picker" width="49%"></a>
</p>

*Select an image to enlarge it or [open the portrait cover](docs/showcase/01-head-fi.jpg). The app screens use fictional posts, messages and listings with illustrative product images. Available actions depend on your Head-Fi permissions.*

### New in 2.3.0

- **About Head-Fi and updates.** Tap **Check for updates** to compare your version with the latest stable GitHub release. If a newer version is available, the app can open its release page. You choose whether to download and install it.

- **Create a thread.** Tap **New thread** in a forum. Add a title and a post. Open **Options & poll** for the prefixes, tags, thread types and settings offered by that forum.
- **Edit a post.** Open a post’s three-dot menu and select **Edit post** when available. Change the text, add a reason if requested and tap **Save**. The editor uses a fresh form with the account’s current permissions.
- **Keep writing later.** Tap the down arrow to minimize a draft and keep reading. Tap **Resume** to return. **Profile → Forum drafts** lets you reopen or delete saved work. A local draft is saved automatically for each discussion, post being edited or forum where you are starting a thread.
- **Quote multiple posts.** Select the plus-in-a-bubble control on posts across pages of one thread. Tap the reply count to compose with up to ten selected quotes. Move quotes up or remove them individually. The original references stay with each quote.
- **Add photos.** Tap the paperclip, choose files and use the arrows on the thumbnail strip to reorder them. Place the cursor and tap **Insert inline** on a photo when the site provides an uploader. Preview shows placement before any upload. File progress appears when you submit.
- **React.** Long-press the reaction button or open the post menu to see available reactions. The animated picker uses labels and IDs supplied by the site. Some themes expose only Like.
- **Polls.** When creating a thread, choose Poll or fill the optional poll fields. Add the question and at least two different choices. In the reader, choose an answer and use **Cast vote** to submit. The reader displays results when Head-Fi makes them available. Votes may be public.

The glass toolbar adapts to the keyboard and short landscape screens. If a forum needs a different form, custom markup or account verification, the editor offers the full website.

### Fixed in 2.2.3

- **Profile → Signature** shows the current signature and lets you edit text, formatting and links. For images and unsupported styles, use **Edit on Head-Fi** to preserve them. Removing a signature requires confirmation.
- **Reply and Quote** recognize Head-Fi’s paired HTML and plain-text editors. Quoted replies keep the original post reference.
- **Reading layout** fades text behind the visible dock so lines no longer peek out beneath it.

### New in 2.2.2

- **Resume reading.** Tapping a discussion in Home or a thread list opens your saved post when reading history is enabled. The unread divider uses Head-Fi’s unread markers or your last saved position. Use the thread list’s three-dot menu for First post, First unread or Latest reply. Search hits and links to specific posts retain their original targets.
- **Post gestures.** Swipe right on a post’s text to quote it. Double-tap the text to add a Like when available. Repeating the gesture leaves the Like in place. Hold for more actions. Links, photos and author profiles keep their own controls.
- **Reading layout.** Both the toolbar and dock slide away as you scroll down the thread. Scroll up to bring them back. Compact post cards highlight the author and mark the original poster as OP. The floating Reply button follows the dock and opens the native editor.
- **Gallery.** Tap a photo, then swipe to move between images on this page. Double-tap or pinch to zoom, drag to pan and reset zoom to swipe again. The download button saves the selected image.
- **New replies.** On the last page of an open thread, a foreground check runs about once a minute. Tap **New posts available** to jump to the first new reply on the returned page. Nothing scrolls automatically. Checks pause when the app is backgrounded or offline, and on metered connections with Data Saver enabled.

The update check requests public latest-post information using the thread number without your cookies. If the site requires verification, the app uses the regular What’s New list with your session. That fallback can only detect activity for discussions shown there. A manual refresh is always available.

### New in 2.2.0

**Forum replies open in a native editor.** In a discussion, tap the reply arrow or **Reply to thread** to start writing. Use the quotation marks to include a specific post. The quote keeps its author and original post reference. Tap the quote to expand it or × to remove it.

- Select text and tap a format, or choose a format before typing. Use bold, italic, underline, strikethrough, inline code, links, undo, redo and clear formatting. Scroll the toolbar horizontally when space is tight.
- Use **@** to insert a username from the current page or enter another name. The emoji picker and your keyboard both work. Head-Fi resolves mentions when you post.
- Use the paperclip when the thread accepts attachments. Review or remove local selections before posting. The sliders show additional options supplied by the thread, such as watching it.
- **Preview** shows a local rendering. **Post** starts uploads and submits the reply. If the site does not confirm the result, copy your text and check the discussion before trying again.
- Login, verification and unsupported forms can still open the website. Moderation, permissions and final formatting are controlled by Head-Fi.

### New in 2.1.3

The top bar shows the Head-Fi name on its own and fits the text to the available width. Use Home in the navigation dock or side rail to return to the feed.

### New in 2.1.1

- Swipe right on a message to quote it, or tap its quote icon. The down arrow disappears at the latest message. Close an empty reply immediately with Back or ×. Text, quotes and attachments still trigger a discard prompt.
- Hold a forum post or tap its three-dot menu to copy text, select an excerpt, share the link or quote the post when Head-Fi allows it.
- Tap the highlighted navigation tab to scroll to the top. Tap again on a nested page to return to its section. Navigation taps use Android’s touch feedback setting.
- The glass dock lightens during scrolling. The landscape rail adjusts to fit all five buttons. A soft gradient separates the reply controls from messages.
- Classifieds remembers grid or list view on this device. Slower pages show placeholders matched to their content. The animation respects Android’s reduced motion setting.

### New in 2.1

- **Market** opens native Classifieds. Switch between a photo grid and a list, browse categories, filter results, compare prices and open listing galleries. Use a listing's seller link to view the member or start a conversation. Listing forms and actions depend on your account permissions.
- **Members** opens a native directory. Signed-out readers can find active posters or search for a username. Tap an author to view their profile, recent activity, feedback, listings, interests and available actions.
- **The envelope** opens your private inbox. Filter by unread or starred, search the current page, inspect participants, quote and reply, or start a conversation. Native forms use the fields and attachment options supplied by the site. Submit only when ready. An unconfirmed result should be checked before retrying.
- The glass theme has a more pronounced rim, a magnified background under the dock on supported devices and a dedicated unread indicator for messages.

### Getting around

| Goal | Where to go |
| --- | --- |
| Read what's new | Home → Latest for the public discussion feed, Featured for editorial stories, or New posts for the forum list |
| See who posted | Topic cards show the starter and latest responder when available. Tap a linked name or avatar to visit the profile. Initials stand in for missing photos. |
| Preview photos | Tap a thumbnail to enlarge it. The app uses available feed, editorial and recently read images without opening each thread to look for photos. |
| Return to a discussion | Home → Continue reading or History. Up to 12 threads retain their most recent visible post. Clear history with the trash icon. |
| Browse topics | Forums → find a forum, then open it to filter or sort the current page |
| Search the site | Tap the magnifier. Enter keywords or a Head-Fi link. For member, date and other filters use Advanced search. |
| Switch to the website | Tap the globe. Tap the book when the current page supports native reading. |
| Use a site-only option | Use Head-Fi's own menu or the four-shapes Explore button. On website pages Explore also lists navigation links found on the current page. |
| Join or sign in | Profile → Sign in or Register. Choose whether to stay signed in on Head-Fi's form. |
| Post or reply | New thread, Quote and Reply open the native forum editor on supported pages. Forum drafts are under Profile. |
| Manage a post | Open its three-dot menu to edit a permitted post or view additional site actions. |
| Follow a thread | Tap the bell. Background updates are opt-in under Profile → Settings → Notifications. |
| Manage activity | Profile → Messages, Bookmarks, Alerts or Watched threads after signing in |
| Read reviews or browse listings | Gear opens the Head Gear website. Market opens the native Classifieds browser. |
| Change the default reader | Profile → Settings → Reading → Native reader. Turn it off to always use the website. |
| Restore site appearance | Explore → Original style on the site, or Profile → Settings → Website → Original website. Reload for previously blocked resources. |

### What to expect

The interface adapts between a floating dock and a navigation rail. Frosted glass, an animated selection indicator and Material 3 controls support light, dark and AMOLED themes. Android 12 and up can blur the content under the native dock. Older devices use tinted panels.

Native pages use OkHttp, Jsoup and Coil. They depend on Head-Fi's HTML and can change when the site changes. RSS can keep recent threads visible before website verification finishes. The in-app WebView supports the actual website, including uploads, in-page search, user-initiated windows and full-screen video. Some flows may require another browser or a site verification step. Head-Fi decides which features your account can use.

### Privacy and device storage

- Forum drafts are saved in app-private storage outside Android backups for the current signed-in account. The app stores text, formatting, quotes, visible options and references to selected documents. Drafts are removed on confirmed submission, discard, deletion, sign-out or account change. Files that cannot grant lasting read access must be reselected. Keep the original files available until you post.
- There is no app-operated server, analytics SDK or crash-reporting service. The app contacts Head-Fi, and pages and media can also contact third-party hosts.
- The manual update check contacts GitHub’s public API using a separate connection with no Head-Fi cookies or account details. It runs only when requested.
- Android WebView holds site cookies. The app backs up the persistent sign-in and trusted-device cookies locally when available. The session store also holds reading history and is excluded from Android backup and transfer.
- Native conversation HTML and form pages bypass the HTTP page cache. Private conversation links are excluded from startup restore. Media, downloads and WebView pages may have their own caches.
- Preferences include the last eligible page, name, avatar link and notification state. Turn off Resume on launch to clear local reading history and stop recording it. Sign out on this device to clear the session and app caches.
- Recently requested pages and images may be cached locally. Offline reading is best effort. Files saved to Downloads remain there until you remove them.
- Background notifications periodically check the site with your saved login. They can be turned off at any time.

## 🔧 Building it yourself

Open the project in Android Studio (Ladybug or newer), or from the command line:

```bash
./gradlew testDebugUnitTest lintDebug
./gradlew assembleDebug          # debug APK
./gradlew assembleRelease        # release APK (signed with keystore/headfi-release.keystore)
```

### Versioning scheme

- **Version name** comes from the git tag (`v1.2.3` → `1.2.3`), or defaults to `1.0.0`.
- **Version code** comes from the GitHub Actions run number plus a fixed offset (currently 2000), so it always increases across tags and branches and stays above local development builds.
- Override either manually: `./gradlew assembleRelease -PAPP_VERSION_NAME=1.2.3 -PAPP_VERSION_CODE=42`.

### About the committed signing key

The existing release key is tracked for compatibility with earlier personal builds. It cannot establish exclusive publisher ownership. Plan a separate protected signing identity and migration before wider distribution. Do not use this key for Google Play.

## ⚖️ License

The code in this repository is released under the **[MIT License](LICENSE)** — free to use, fork, modify, and redistribute, including commercially.

Two things sit outside that license:

- **Head-Fi trademarks** — the "Head-Fi" name, logo, and related marks belong to Head-Fi.org and are not covered by the MIT grant (see [NOTICE.md](NOTICE.md)). Forks must carry their own unofficial disclaimer.
- **The Head-Fi.org site itself** — the client displays public content and signed-in pages available to your account; the community and its content belong to Head-Fi.org.

## 🙏 Acknowledgements

- [Head-Fi.org](https://www.head-fi.org/) — the best headphones community on the internet, and the sole subject of this client.
- The Head-Fi name, site, and logo belong to Head-Fi.org. This unofficial client claims no rights over them.
