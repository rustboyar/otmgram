# How Otmgram works

What the app does in detail, how the code is laid out, and why some things are the way
they are. For building and testing, see [DEVELOPMENT.md](DEVELOPMENT.md).

## Stack

- Kotlin and Jetpack Compose, minSdk 29 (Android 10); arm64-v8a (debug builds add x86_64 for the emulator)
- TDLib, built from source at a pinned version (`scripts/build-tdlib.sh`)
- Coroutines and Flow, Hilt, Navigation Compose with type-safe routes, DataStore, WorkManager
- Coil (images), Media3 ExoPlayer and Transformer (video and audio, cropping round videos), CameraX (recording round videos), lottie-android (animated stickers), MapLibre (maps)
- `api_id` and `api_hash` come from `local.properties` into `BuildConfig`, never into git

## Structure

- `core` (TDLib client, media, location, logging), `data` (repositories, and how messages and senders read: `MessageSummary`, `People`), `sync` (notifications, the background connection and checks), `ui` (screens and their view models). Dependencies point from `ui` to `sync`/`data` to `core`, never back; `SessionCleanup`, which ties logout across them, sits next to `OtmgramApp`
- Everything takes `TelegramClient` (requests, updates, the states the app watches), not `TdClient`, which only app start uses. Collectors on the main thread take `TelegramClient.updates(keep)`, filtered on TDLib's thread
- Background work runs in the app's scope, whose handler logs what nothing else caught instead of crashing; long-lived loops (notifications, the scheduler) catch everything but cancellation
- Navigation by type-safe routes (`ui/Routes.kt`, kotlinx.serialization); view models read their arguments with `toRoute()`. Screens above the chat list go through `screen<T>()` in `AppRoot`, which makes the device's back act as the screen's own
- Composables take app types only (`FileState`, `Sticker`, `Account`, thumbnails as JPEG bytes); view models are where TDLib types turn into those
- TDLib's message objects are mutable and can't be copied; the open chat changes them in place and `ChatHistory.version` marks each change, before they become immutable `MessageItem`s
- The chat screen's state is split into holders that take what they need as functions, each tested: `DraftComposer` (input bar, drafts), `ChatLocation`, `PinnedMessages`, `ChatSearch`, `ChatSelection`, `StickerPanel`, `OutgoingQueue`, wired together by `ChatViewModel`; its types are in `ChatModels.kt`, `MessageItem` marked `@Immutable` so unchanged bubbles skip recomposition. Turning messages into items keeps each message's parsed content by content object (`ItemCache`), so an update costs the changed messages; the list's rows (days, unread line, albums) are built off the main thread (`ChatViewModel.rows`). Values that change many times a second (voice playback, the scroll position for the floating date) are read through lambdas or `derivedStateOf`, in the bubble or composable that shows them
- `ui/format/Formats.kt` formats times, dates, durations and sizes with "today" and the time zone as parameters. `AppClock` combines the saved hour format with Android’s clock setting. `LocalClockFormat` supplies that choice to Compose, including the scheduling picker. Durations use elapsed minutes and seconds.
- Texts are resources, one file per area (`res/values/strings_chat.xml`, `strings_settings.xml`, …; shared words in `strings.xml`). Composables use `stringResource`; other code gets `Strings` injected, and unit tests use `TestStrings`, which reads the same files. Units (KB, MB) and date patterns stay in code

## Scope

- Chat types: private chats and groups. No channels, no forum topics (forum groups show as one history)
- Links, @mentions and "forwarded from" headers don't lead to other chats: web links open in the browser, everything else is plain text
- Stories, secret chats and several accounts remain outside the app’s scope. Some uncommon Telegram messages have a short description only. `CompatibilityTest` checks message and push content types against the bundled TDLib API.

## Telegram connection

- `TdClient` is the one TDLib instance. It sends TDLib its parameters, and makes a fresh instance after logout closes the old one
- Online status: the account is online while the app is on screen and offline otherwise (TDLib's `online` option, following the app's lifecycle), as in Telegram's apps and as Telegram's API terms require. Background checks and the background connection leave it offline
- TDLib is told about network changes, so it reconnects at once rather than on a timeout, and again after the app was away for a while
- Otherwise TDLib disconnects 5 s after the app leaves the screen and after each background check (`TelegramClient.disconnectInBackground`), unless a live location is being shared or Instant notifications keep it connected; Android would freeze the process with its connections open

## Login and the folder

- TDLib's login steps: phone number, code, two-step verification password. Registration, QR login and the other steps aren't supported: the screen says to use the official app
- Logout: `logOut`, then TDLib's database, the chosen folder and the media cache go (see Security)
- After login, the folder is picked from the account's folders and stored in DataStore; Settings → Folder → Change picks another
- The chat list: `getChats(chatListFolder(id))`, reloaded shortly after any update that affects it; dates older than a week are day first (23.10.26) in any language. Search finds the folder's chats by name as you type, above messages in the folder's chats (`searchMessages` over all chats, as TDLib can't search a folder; pages are kept for the folder's chats until 20 are found or 5 pages are looked through, then more on scrolling), newest first; a result opens its chat at the message (`ChatRoute.messageId`), marked for a moment
- In the chat list, tap a conversation to open it. Long-press the row to show chat actions. Pin and Unpin use `toggleChatIsPinned` for the folder. Pinned chats without unread messages show a pushpin. Mute and Unmute use `setChatNotificationSettings` across Telegram clients and are unavailable for Saved Messages.

## Chats

- In a conversation, tap the message bubble to open its actions, including Bookmark. Long-press the bubble to start selection. The selection bar offers Reply for one message or album when TDLib allows it.
- While selecting, taps on the row, including its files and reactions, toggle selection. `ChatSelection` reconciles selected IDs with each history change. Copy requires text or a caption. Each row exposes one checkbox with a spoiler-safe preview.
- History is paged. Message actions include replies, editing text or captions on photos, videos, GIFs and voice messages, deleting for yourself or everyone, and forwarding within the chosen folder. Hiding the sender forwards a copy with `forwardMessages(sendCopy)`. A copy can omit the caption with `removeCaption`.
- Reaction chips show faces when all senders are known and there are at most three (`recentSenderIds`). Otherwise they show the count. Newly chosen emoji pulse once. The open menu follows `updateMessageInteractionInfo` and lists who reacted with what using `getMessageAddedReactions` when allowed, or the recent senders.
- While the app is in the background, an open chat is closed for Telegram (`closeChat`; reopened on return), as an open chat gets all its updates, and the chat list stops reloading (`AppVisibility`); the process lives for days with Instant notifications
- A chat opens where it was left, while the app runs (`ChatPositions`: the message at the bottom of the screen and its offset; loaded with the newest pages if it's within 4, else around it, as a jump). Left at the newest, or for the first time, it opens at the first unread message, else at the newest
- Messages are marked as read as they show on screen (`viewMessages`), including every message in an album. TDLib tracks reactions for recently viewed messages in open chats, so scrolling back or reopening a chat reports them again. Groups show the sender's name above the first of their messages in a row and their picture beside the last (a row ends at a day's line)
- In-chat search uses `searchChatMessages` with optional sender and type filters. `ChatSearch` follows `nextFromMessageId` when stepping past the oldest loaded result and ignores duplicate IDs. Matches are numbered from the newest. A “+” indicates more pages because TDLib’s total is approximate. Changing the query or filters cancels outstanding page requests.
- Date jumps and scheduled sends share a themed Compose calendar. `getChatMessageByDate` uses the end of the selected local day. A date jump preserves the query, filters, loaded matches and position for Back to match.
- Bookmarks keep IDs in local preferences. The chat header opens a list resolved through TDLib. The search menu also offers a Bookmarks filter.
- Each launcher widget stores the chat ID and last title together so it can be drawn after a restart. The widget and message notifications request a fresh task. Both initial launch and `onNewIntent` check selected-folder membership before opening a chat over the list. Logout clears bookmarks and widgets.
- The poll panel maps shuffled options back to TDLib option indices. Result bars and quiz answers require `canSeeResults`. Voting follows the poll’s restrictions and revoting flag. Checklists use task IDs and require both `canMarkTasksAsDone` and the current user’s Premium status. The chat observes account updates and checks permissions again before sending changes.
- Preview text masks spoilers using TDLib’s UTF-16 offsets. Explicit quotes take precedence over a preview of the entire original and inherit matching spoiler ranges. Only the bubble can reveal a hidden span on tap. Push payloads without entities use a generic message or media label until TDLib provides the formatted message.
- Custom emoji use inline Compose content and the sticker renderer. The repository caches up to 256 resolved stickers in memory and clears them at logout. Unicode remains visible if a sticker cannot be loaded.
- Mentions (`Mentions.kt`): an "@" typed at the start or after a space, in a group, lists matching members (`searchChatMembers`, without you) over the input bar. A pick puts in "@username", which Telegram finds in the text itself, or the name, which `DraftComposer` links to the person (`textEntityTypeMentionName`) where it still is when sent
- Jumping to a message that isn't loaded (a search result, a pinned or replied-to one) loads the messages around it in its place, in one request, as Telegram does; scrolling loads more either way, and ↓ goes back to the newest. Meanwhile new messages aren't added (they'd leave a gap); sending something brings the newest back. The list glides to the message jumped to (from far away it jumps close first, so the glide stays short); it's then marked for 2.5 s: a band across the row, a ring round the bubble and a small bounce. While scrolling, the day of the top row floats over the list
- Pinned messages: the bar under the title shows the newest; a tap goes to it and moves the bar on to the next older one ("Pinned message 2 of 3"), and with several, a button lists them all. Pin and unpin from the message menu where `canBePinned` allows, for everyone, without notifying
- Scheduled messages: a long press on send offers in an hour, this evening (20:00, while over an hour away), tomorrow (09:00) or a picked date and time (`MessageSchedulingStateSendAtDate`); text only. TDLib sends scheduled messages as updates too: `ChatSession` keeps them out of the history, in their own list (`getChatScheduledMessages`, asked for again after updates about them). A bar above the input lists them: send now or change the time (`editMessageSchedulingState`), edit in the input bar, delete
- Contacts: a person's profile has Share, which sends them to a chat of the folder (the forward sheet): as a contact card (`inputMessageContact`) if their number is known, as Telegram refuses one without, else as their t.me link. A contact received shows as a card (face if they're on Telegram, name, phone); a tap opens their profile
- Profiles (`ui/profile`, `ProfileRoute` with a user or a chat id), from a chat's title or a group sender's picture: a person's picture (their photos paged through, `getUserProfilePhotos`), name, status, phone, username, bio, birthday (`getUserFullInfo`); a group's picture, title, members count, description and members (`getBasicGroupFullInfo`, or `getSupergroupMembers`, recent, up to 200; owner and admins first, with their titles). Mute or unmute; "Open chat" only for a chat in the folder. Details copy on a tap. Below, tabs of what the chat with them (or the group) has shared, each with its count (`getChatMessageCount`; empty ones hidden) and a group's members first: Media (a grid of small photo sizes and video thumbnails, opening the viewer), Files, Links (the first link of a text or caption, with the preview's title and picture when it's of that link; media links play in the app) and Voice (voice messages playing in place, round videos in the viewer). `SharedMedia` loads them with `searchChatMessages`, 60 at a time as the list's end comes into view, keeping each kind as loaded. The tabs stay pinned (a sticky header); each keeps its scroll position, and one opened while scrolled down starts under them. A long press shows the message in its chat, if that's in the folder
- DraftComposer saves drafts to Telegram when leaving a chat. SavedStateHandle keeps the local text and reply ID across process recreation. Reply previews can arrive later, including while editing a message. The edit has separate formatting ranges copied from the original message or caption. Each change moves the ranges so independent corrections leave the text between them intact.

## Media

- Albums (`mediaAlbumId`) show in one bubble: photos and videos in rows of up to three, each row as tall as its pictures' shapes allow, the caption below. The menu, reactions and time belong to the captioned message (or the first); forwarding, selecting and deleting take the whole album. An album with several captions, or one that failed to send, shows as separate messages
- Photos full screen with zoom; swiping through an album
- The Media3 player uses a complete local path when TDLib provides one, including for outgoing videos. Otherwise `TelegramVideoSource` reads windows of up to 512 KiB on the loader thread. `FileTransfers` serializes synchronous TDLib range and full downloads per file. While a save runs, playback can still read downloaded prefixes. The viewer keeps a thumbnail until the first frame, reports buffering, falls back to a full download on streaming errors and offers a manual retry if recovery fails. The viewer checks message permissions before offering reply, forward and delete.
- Voice messages: waveform with progress, one shared player (`AudioPlayer`); a tap or drag on the waveform jumps there (starting it there if it wasn't playing), and 1× / 1.5× / 2× is kept for the next ones
- Round videos: play muted in place (their sound not decoded), clipped to a circle; a tap turns the sound on and grows it (190 → 280 dp), scrolled into view
- GIFs loop muted in place
- A standalone animated emoji (`messageAnimatedEmoji`) uses the sticker renderer when its file is ready. The original emoji stays available for copying, editing and previews.
- Stickers: WEBP, TGS (Lottie, merge paths on); WEBM shows its still thumbnail (Android's decoders don't support its transparency)
- Downloads: photos, round videos, stickers, avatars and video thumbnails once their message is on screen; videos, voice messages and GIFs on tap (voice then plays, a GIF then loops; a tap stops the download); files on tap. A download started for a message on screen is cancelled when its message scrolls away unfinished. A size limit in Settings (`optimizeStorage`, at start and after each check)
- Received files: name, size, progress; open in another app (FileProvider); "Save to Downloads" in the message menu; audio files show as files
- Links to YouTube (videos, Shorts, youtu.be), Instagram (posts, reels) and TikTok (videos, short links) get a card under the text, with the title and picture of Telegram's preview when there is one. A tap plays it full screen in the site's own embed player in a WebView: youtube-nocookie, instagram.com/p/…/embed, TikTok's player/v1 (short links followed first). No login. Nothing reaches the site before the tap; its cookies and storage are dropped on leaving; navigating away from the player opens the site's app or the browser, as does "Open in app". YouTube plays only inside a page of the app's (the embedder it requires). Rotating keeps it playing (the activity handles rotation itself)

## Sending media

- The Android share target accepts text and granted content URIs. The recipient can be changed until Send. Review uses a separate text field or attachment caption and preserves the chat’s synced draft and reply. `OutgoingMedia.stageShare` snapshots granted URIs into the outgoing cache before enabling Send. Cancellation removes unconfirmed copies. Confirmed copies follow outgoing file retention so preparation and TDLib uploads can continue after the activity closes. The queue retains only unsent items after a partial failure.
- The photo editor works on a private copy up to 2560 pixels on its longest side. It supports rotation, a square crop, drawing and text. Voice recordings can be reviewed and discarded before sending.

- The paperclip opens `GallerySheet`. The user can grant optional library access or choose individual items through Android’s picker. On Android 14 and later, a limited grant exposes only the chosen items. The gallery checks permissions on resume and uses `DeviceGallery` to read visible photos and videos from MediaStore in batches, ordered by date added and ID. It looks up folder names when the album menu opens.
- `OutgoingQueue` owns one `MediaDraft` per selection. Its URI list determines send order and the numbers on the gallery tiles. A separate preview URI lets users inspect an unselected item without changing the list. Caption, quality, selected item, per-photo edits and the open tool survive configuration changes. The sheet stays in place during discard confirmation. The editor restores the open album and grid position on return. Picking is limited to ten items. Incoming shares can span several albums.
- `MediaPreviewScreen` fits the selected photo and hides editing controls while typing. The album view supports tap-based moves, removal and undo. `EditSession` keeps changes local until Apply. Back confirms unsaved tool changes. A continuous gesture or text entry creates a single undo step, and an interrupted gesture restores its starting state. `PhotoEdits` stores crop, quarter turns, strokes and a text label in normalized coordinates, plus an optional film. The preview, edited thumbnails and export share the same drawing code. Export renders one JPEG per edited still from a copy, up to 2560 px even at Original. Sending as files bypasses edits and compression.
- Multiple photos and videos go as an album with one caption on the first item. GIFs go separately. Video thumbnails have a play badge. `LocalVideoPreview` prepares Media3 on tap, pauses on focus loss and releases the player when the item leaves the screen.
- Quality, chosen per send (default in Settings, HD unless changed): SD scales photos to 1280 px on the long side as JPEG and re-encodes videos to 480p H.264 (short side), about 1.2 Mbps; HD to 2560 px and 720p, about 2.5 Mbps; Original leaves unedited items as they are. AAC audio; frames stored upright, without a rotation flag. Media already that small stays as it is (Telegram recompresses photos to at most 2560 px, but never videos)
- Files: any type, several at once, with a caption; sent as they are
- Uploads show progress and can be cancelled. Copies of sent files are removed after 3 days
- The microphone beside the video circle or Send starts recording without consuming the text draft. Voice messages use OGG/Opus (MediaRecorder) with levels sampled for the waveform. Recordings under 0.7 s are dropped. Stop opens the local preview. Trash and Back ask before discarding the recording.
- Film looks for photos sent: tungsten's core (Rust, github.com/ian-te/tungsten, MIT, pinned in `film/Cargo.toml`) behind a small JNI bridge (`film/`, built by `scripts/build-film.sh`), called through `core/media/FilmLook`. The glow is pooled once from the photo at 2560 px (`FilmLook.Mask`), then the preview (1100 px), the strip's squares and the photo sent are developed with it, so the preview is what's sent. Several can develop with one mask at once (tungsten shares it between threads since 2931482); closing it waits for those running. Photos with a film go as JPEG at most 2560 px, Original too (Telegram keeps photos no larger); videos and GIFs go as they are. The send preview starts at None; the last film used is offered first (`AppSettings.lastFilm`)
- Round videos: their own screen, front camera (mirrored) or back with CameraX, switchable while recording (one `VideoCapture` for the screen and a persistent recording, rebound to the other camera), cropped to 480×480 by Media3 Transformer, at most 60 s. Pinching the preview adjusts CameraX zoom within the current lens’s limits before and during recording
- `ComposerPanels` gives the keyboard, stickers and attachments one shared area below the input. It remembers the keyboard height for stickers, caps the picker on short screens and animates height changes. While typing, the paperclip moves to the sticker tabs. A long press on the sticker button also opens attachments. A chevron in the sticker tabs expands or collapses the picker.
- Media and file previews edit a copy of the current draft. On confirmation, `DraftComposer.takeCaption` passes the caption with named mentions and the reply target to `OutgoingQueue`. Cancelling leaves the draft unchanged. The selection stays in place during preparation. A failed send returns to the affected item and restores the unsent caption if the composer is still free. Accepted items stay out of retries.
- Sticker picker: recent stickers and installed sets, shown still; a long press previews one, animated. Sending a sticker uses the current reply target and keeps any typed draft

## Location

- Maps: MapLibre with OpenFreeMap vector tiles (no API key, no Google services). Bubbles show static snapshots; the full map is interactive and shows the distance to someone else's location
- Privacy: previews are city-level (zoom 10, tiles of about 25 km), so the tile server learns only the rough area; the pin is drawn on the phone; detailed tiles load only when the full map is opened
- Received locations, static or live: live ones move with each update and say when they were last updated
- Sending the current position: Android's `LocationManager` (no Play services), fine location permission
- Sharing live for 15 min, 1 h or 8 h (`inputMessageLocation` with `live_period`):
  - a foreground service of type `location`, with a notification and a stop action; started while the app is open, so "while using the app" permission is enough (no background location)
  - `editMessageLiveLocation` when the position changes noticeably, at most every 30 s or so; stops at the end, on "Stop", or on logout
  - the end is an alarm (fires while the phone sleeps); logout ends it in the chat first (TDLib can't once logged out); a message Telegram hasn't confirmed when sharing fails, stops or is replaced is withdrawn, so it isn't sent later
  - a share whose process was killed is ended at the next start, from TDLib's list of the app's active live locations
- Not done: proximity alerts, heading, resuming after the service is killed

## Notifications

- TDLib's notification API decides what to notify (`sync/NotificationCenter`): it applies mute settings and mentions in muted groups, waits a moment so a message read on another device never alerts, and removes notifications when messages are read anywhere or deleted. `MessagesNotification` shows them, behind `NotificationDisplay`
- Shown: only the folder's chats; nothing while the app is open (opening it clears them); nothing that was there when the app was last open (message ids per chat, recorded on start and stop)
- TDLib keeps at most 25 groups, counting chats outside the folder, which this app never reads: a folder chat's notification pushed out that way stays until it's read
- One notification per chat, bundled when there are several: the sender and text of each message, or with text off only the chat and "N new messages". Each new message alerts once (the newest alerted notification id is stored, as TDLib's ids persist); edits and removals are quiet. A tap opens the chat. No reply or mark-as-read actions, on purpose
- Message text is off by default, so nothing readable reaches the lock screen whatever Android's settings. With it on, the lock screen gets a version without text or names; a chat whose previews are off in Telegram never shows text
- Delivery: notifications come while the process runs. In the background Android soon blocks the app's network, so a check (`CheckWorker`, needs network) reconnects TDLib and waits for its pending notifications
- Three modes in Settings: Instant, Periodic (the default), Off
- Instant (`sync/ConnectionService`): TDLib stays connected in the background, in a foreground service (type "special use") with a silent, minimized notification, so messages come in as they're sent. A backup check runs every hour. The service starts with the app, after the phone starts and after an update; Android allows starting it only then, so if it's stopped otherwise it's back the next time the app opens
- While the phone sleeps nothing runs, and Telegram closes a connection that hasn't pinged for about 2 minutes, so an alarm wakes the phone every minute (inexact, allowed while idle) to send one tiny request, which TDLib sends with its ping; a closed connection is reopened then. It sends nothing while the app is on screen or there's no network, and stops itself if the service isn't running in the process (the process killed, then Instant turned off). With the connection kept open, coming back to the app and the hourly check don't reopen it In Doze Android lets it run less often, about every 2 minutes, so a message can be that late
- Settings ask to turn off battery optimization for the app while it's on (Android's own dialog), since it can close the connection
- Earlier versions used Telegram's push through UnifiedPush (ntfy). Telegram skipped pushes for minutes after a client was connected or online, so messages came up to an hour late (the backup check); the app now tells Telegram to stop pushing once, on update
- Periodic: every 15 min, 30 min, 1 h or 3 h. Android's Doze may delay checks while the phone is idle
## One-to-one calls

- `sync/Calls` handles pending, accepted, connected and ended calls. It checks folder membership for incoming calls and before dialing or answering. Outgoing calls also check TDLib's voice and video capabilities for the peer. The caller must confirm before dialing.
- `CallNotifier` plays the Calls channel sound while the call screen is visible. When the last screen stops, it posts a ringing notification instead. Both paths respect notification settings. Both versions of the notification omit the caller’s name because Android can show the full version while locked. Opening the alert shows the caller in the app. The user can also decline directly. Reliable background ringing needs an active connection such as Instant.
- `CallService` runs in the foreground with microphone and optional camera access after user approval. Losing audio focus leaves the call running. `CallAudioRoute` monitors headsets and holds a proximity lock only while using the earpiece on supported phones. The video dialog keeps the screen awake until minimized or closed.
- `CallUi` handles accepting, minimizing, reconnecting and finishing. Back minimizes a ringing call. The original connection time survives a reconnect. A minimized call shows its result in the return banner. A background failure can post a generic notification when notifications are enabled.
- Voice-only answers retain the Telegram call type for signaling. They start a microphone-only service, skip camera capture and omit the video playback source. After denial the user can grant permissions in Settings and try again.
- TDLib negotiates the call and forwards signaling updates. `core/call/CallEngine` uses NTgCalls for audio and video, passing the negotiated key in memory and honoring `allowP2p`. A direct connection can reveal each participant's IP address to the other. On cellular networks with relays, the media engine uses the default data route unless Telegram specifies otherwise. The app log records call stages, network type, signaling counts, failed operation, exception type and TDLib error code when available. It omits exception messages and signaling payloads.
- `CallCamera` opens for an outgoing video preview with camera permission or after answering an incoming video call. The preview closes when the confirmation screen leaves the foreground. An unconfirmed preview has no microphone or signaling. After connection the same camera supplies timestamped I420 frames to NTgCalls. Lens changes update preview mirroring on the first frame from the new lens and leave the microphone running.
- The opt-in emulator tests exercise two local peers during audio focus changes, Back while ringing, a voice-only answer, camera switching and notification privacy. Interoperability with Telegram on physical devices, network transitions, Bluetooth and background ringing still need testing on real devices.

## Design

- "Misty sunrise": warm paper with a faint grain, a sky band with slate ridges over the chat list, apricot bubbles for your messages, slate as the one accent, soft unread pills. Fraunces only for the folder name, Inter for everything else (both OFL, bundled; Inter covers Latin and Cyrillic, Fraunces only Latin)
- Day, Evening and System share one Compose palette interface. The main activity and widget picker wait for the saved appearance before their first draw. On Android 12+ the app synchronizes the choice with UiModeManager for subsequent launch windows. Android 10–11 skip the system window preview. Keep the launch colors in values and values-night in sync with Palette.Paper. Evening uses a moonlit mountain scene, dark surfaces and light system bar icons.
- Built by hand in Compose: `ui/theme` holds the palette, type, line icons, and components (sky band, buttons, pills, fields, generated pattern avatars for chats without a photo, sheets, dialogs)
- Things to tap that are drawn smaller than 48 dp keep 48 dp of room around them
- Motion: quick enough not to wait for, slow enough to follow. Small changes take about 160 ms (bars fading between chat, search and selection; the menu growing from the tapped bubble; the jump button); chat rows fade in and move with a soft spring; scrolling to a message glides only the last 12 rows. Pages slide in 280 ms (`AppRoot`)

## Security

- TDLib's database and login are encrypted with a random 32-byte key (without one, TDLib uses a built-in key, i.e. none). The key is stored encrypted by an Android Keystore key, which never leaves the device (`core/td/DatabaseKey`)
- Older unencrypted databases are encrypted once logged in. Opening (`core/td/DatabaseOpener`): if the database doesn't take its key (TDLib's error 401; stopped mid-switch), it opens without, and only then is the key file dropped and a new key applied; if it's encrypted and the key can never be read again, the local database is deleted and the app asks to log in again. Anything else (a busy Keystore, a full disk) is retried with backoff, never treated as a lost key
- Downloaded and sent media are plain files (TDLib encrypts only its database)
- After logout, from this phone or elsewhere (`SessionCleanup`): TDLib deletes its database and downloads; the app removes sent copies, shared log archives, TDLib's log (emptied, as the next instance already writes to it), map tiles, its notification marks and shown notifications. Its own log stays (no message text, names, or file paths: exception messages are redacted), as do device settings
- A chat opens from the launch intent only if it's in the selected folder: the launcher activity is exported, and opening a chat marks what it shows as read
- Session backups (`scripts/session.sh`) include the key file, so encrypted ones only restore into the same installation
- Releases are signed with one key, kept outside git; Android installs updates only with the same key

## Logging

- No remote crash reporting (it would send data to a third party); logs stay on the phone
- `Exception.userMessage` maps recognized Telegram codes and Android exceptions to string resources. Unknown failures use a feature-specific message or a generic retry prompt. Raw diagnostics stay out of notices, sign-in forms and recording errors.
- `AppLog`: logcat plus `files/logs/app.log` (512 KB, rotated once): app start with version and device, login and connection changes, each background check and its outcome, notifications, live location, every caught failure with its stack trace, and crashes
- TDLib's warnings and errors go to `files/logs/tdlib.log` (2 MB). TDLib prints whole messages and users in some of them, so this log can contain message text, names and phone numbers
- Settings → Share logs: a zip with the app's log and the device info, through the share sheet; TDLib's log only if chosen in the dialog, which says what it may contain
- Never logged: message text, names, phone numbers, file names (exceptions that carry a path aren't logged with it)

## Ideas, not built

- A "my location" button on the map
