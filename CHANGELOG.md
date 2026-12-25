# Changelog

What changed in each release of Otmgram, newest first. Versions are
MAJOR.MINOR.PATCH; while the first number is 0, anything may still change.

## Unreleased

## 0.9.7 - 2026-12-25

### Added
- An incoming call opens its own screen on a locked phone, like any phone call. Who is calling stays hidden until you unlock or answer.
- Polls, quizzes, checklists and photo captions in the viewer can show their hidden text: “Show hidden text” in a poll or checklist, a tap on a caption.
- A bookmarked message carries a small mark beside its time. The Bookmarks list notes that bookmarks stay on this device.

### Changed
- Mute, Speaker and Camera in a call are labelled, and a filled button means on. The controls and the timer stay during a reconnect, which the call now says.
- A call on the mobile network puts an Otmgram call on hold with the microphone muted, and the call resumes afterwards.
- Someone calling while you are in a call or one is ringing is declined as busy, and the call appears in the chat.
- A call the other side declined says Declined, as the chat history does.
- Discarding photo edits is confirmed with the same red Discard as elsewhere.
- The text tool opens with the keyboard, and the hint about positioning appears once there is text.
- The Bookmarks button has its own icon, and Remove bookmark shows a filled one.
- The search counter shows the total number of matches when Telegram reports it, instead of a “+”.

### Fixed
- Choosing Edit while searching closes the search, so the edit is visible.
- The search arrow no longer offers one more page after the last match.
- Fixing a typo inside a link keeps the link, and a letter typed or deleted right beside a link, mention or custom emoji no longer removes it.
- Sending a second set of photos while the first is still being prepared sends it after the first, instead of doing nothing.
- A share that fails after “Continue in chat” is retried with its own caption and no longer takes the chat’s draft and reply.
- A failed photo or video send says why when Telegram’s reason is known, such as no permission to send, a file that is too large, or how long to wait.
- “Too many attempts” messages say how long to wait.
- A share with an empty entry no longer crashes the app. A share Otmgram can’t read is announced instead of silently opening the chat list, and reopening the app from Recents doesn’t offer the last share again.
- Shared files too large for Telegram or for the free storage are refused before copying, with the reason. Copies that were compressed for sending are removed once sent.
- “Send as files” waits until every item can be read.
- A crop of a large photo is cut from more of the original, so it stays sharp.
- A call picked up just before the ringing time ran out is no longer ended while connecting.
- Someone calling right after a call ended is no longer missed while the previous call’s result is still on screen.
- The voice preview’s buttons stay where the recording bar’s were instead of dropping onto the gesture bar.
- A voice message being recorded in one chat can’t be sent or discarded from another.
- Jumping to a date without messages names the day it shows; a date before the first message opens the first message instead of failing.
- A vote being sent is marked as yours right away.
- The message field shows “Message” when the chat’s name doesn’t fit, instead of a cut-off hint.
- The selection circle in the gallery is visible on bright photos.
- Another app can no longer make Otmgram open a particular chat.

## 0.9.6 - 2026-12-22

### Added
- Answer an incoming video call with voice only. This uses the microphone and leaves video off for the call.
- Chat history shows incoming and outgoing calls, their duration or why they didn’t connect.
- Choose System, 24-hour or 12-hour time with AM/PM in Settings. The scheduling picker follows the same choice.
- Pinch the camera preview to zoom before or while recording a video circle. Tap the zoom level to reset.

### Changed
- Tap the microphone beside the video circle or Send to record a voice message. Any typed draft stays in the composer.
- Open Bookmarks from the chat header. Adding or removing a bookmark shows a confirmation.
- Search filters show the active choice. Jump to date uses the same calendar as Send later and keeps your place in the results.
- Review shared text separately from your draft. Back takes you to the chat list so you can choose someone else.
- The recording bar uses a Stop button for voice preview. Playback sits between Trash and Send, and discarding a recording requires confirmation.
- Voted and closed polls show result bars when Telegram makes results available. Your answers are marked for screen readers too. If you can’t vote, the poll explains why.
- Checklists are read-only unless you have Telegram Premium and permission to update the tasks.
- Incoming notifications omit the caller’s name even when the phone is unlocked. Open the call screen to see who is calling.
- The video call preview keeps the camera switch without a front or rear camera label.
- Tap a gallery tile to preview it without selecting it. You can play a video, select the item, or send a single photo directly from the preview.
- Apply keeps an edit. Style opens text formatting. Filters, Reset and text Size each have distinct icons, and the gallery menu groups folders under Albums.

### Fixed
- Sign-in, chat actions, live location and recording failures show recovery instructions without exposing Telegram codes or private file paths.
- Fixing several typos in a message or caption keeps the formatting, links and mentions between edits.
- A reply keeps its target when Android restores a newer draft or when the draft arrives during an edit.
- Selection follows message deletions. Tapping a file or reaction toggles selection, and Copy appears only for text or captions.
- The first screen uses the saved appearance. On Android 12 and newer the launch splash follows it too.
- Timestamps and video durations stay legible over bright backgrounds. Opening a sheet now darkens the chat in Evening.
- Search continues past 100 matches. The counter starts at the newest match and shows a “+” while more results are available.
- Conversation widgets save the title and chat together. Opening a chat from the launcher or a notification also works when Android reuses the activity.
- Shared files are copied before Send becomes available, so leaving the chat after sending no longer interrupts access to the original files.
- Saving a video and watching it can run together. Videos already on the phone play locally. The viewer shows progress while buffering and offers Retry if playback fails.
- Spoilers stay hidden in replies, chat previews, notifications and message selection. A notification without formatting shows the message type until the full message arrives.
- Sender names and chips have more room around stickers, video circles and animated emoji. Events such as group photo removal now appear as service notes.
- Calls prefer connected headphones. Video keeps the screen awake while visible. On supported phones, the display turns off at your ear during voice calls.
- A dropped call shows “Call disconnected” even when minimized. If you deny microphone or camera access, the call screen offers a shortcut to Settings.
- A failed send keeps the unsent items, edits and caption in the preview. If an item can’t be prepared, you can replace it in place.
- Back asks before discarding changes in a tool. Crop handles take priority over Android’s edge gesture, and an interrupted gesture leaves the previous edit intact.
- Undo rolls back a whole text entry or size adjustment in one step.

## 0.9.5 - 2026-12-22

### Changed
- The photo stays in place when you open Crop, Draw, Text or Film. Use the back arrow to cancel, or tap Crop or Apply to keep the edit.
- Film filters fit in one horizontal row. Scroll or tap the arrows to browse them.
- Discard has a red trash icon and a tinted button to distinguish it from Cancel.
- Back on an incoming call sets it aside while it keeps ringing. Tap Return to call or the notification to answer or decline.
- Editing a message keeps formatting on unchanged text. Replacing a mention or link clears the old contact or destination.

### Fixed
- In the Evening theme, avatar initials, the time on stickers and the labels on videos and link previews are readable again, and sheets dim what's behind them.
- A sticker or large emoji in a group no longer cuts off the sender's name or the time.
- A call no longer ends when you play a voice message or video, or when another app plays sound.
- If sending photos or videos fails, the preview reopens with the unsent items in order. It keeps their edits and any unsent caption.
- A restored draft keeps its reply even if you send before the preview loads. You can also cancel the reply immediately.
- Tapping Reply while editing a message leaves the edit and returns to your draft. It no longer sends the old text as a new message.
- An edit no longer drops the reply you had started. The reply returns with your draft.
- A chat widget opens its own chat even when Otmgram is already open, and keeps its name after a restart or an update.

## 0.9.4 - 2026-12-21

### Changed
- Browse photos and videos inside Otmgram. Tap a photo to review it or use the numbered circles to select several. You can grant optional library access, manage the photos you share on Android 14 and later, or choose individual items with Android.
- The caption field and Send button sit directly below the gallery without a date or recipient line.

### Fixed
- Back and the close button now ask before closing a selection. Cancel keeps the gallery in place without adding a second preview strip.

## 0.9.3 - 2026-12-21

### Added
- Open recent photos from the paperclip on supported phones. Select up to ten items, add a caption and send from the gallery, or review the full photos first. Other phones keep the system picker.
- Add, replace, reorder and remove photos in an album. Tap Undo to bring back a removed photo and its edits.
- Crop and rotate photos, draw with a pen or eraser, position styled text, and compare film looks. Each photo keeps its own edits. Apply a film to all selected photos in one tap.

### Changed
- The preview fits the whole image and makes room for the keyboard while you write. Tap the quality button to see sizes or choose SD, HD or Original. Use the menu to send original files without edits.

## 0.9.2 - 2026-12-20

### Added
- Preview your camera privately before starting a video call. The screen identifies the active camera and lets you switch lenses before dialing.

### Fixed
- Incoming calls ring on the call screen while Otmgram is visible. The incoming notification returns if you leave the app.
- Kept the microphone running during camera switches and synchronized preview mirroring with the first frame from each lens.
- Adjusted video frame timing and limited audio buffering to reduce lag.
- Improved call setup on mobile data. The call screen now distinguishes key exchange from connecting audio and video.
- Message and caption fields now ask the keyboard to capitalize the start of each sentence. Your keyboard settings still apply.

## 0.9.1 - 2026-12-20

### Fixed
- Fixed a crash introduced in 0.9.0 when opening a chat from the chat list or the media viewer.

## 0.9.0 - 2026-12-20

**Calls are experimental.** Audio and video passed local emulator tests. Calls with the official Telegram client still need testing on physical devices. For background ringing, choose Instant in Settings and allow notifications. Direct calls can reveal your IP address to the other participant.

### Added
- Vote in polls and quizzes, update checklists, see inline custom emoji and read the quoted part of a reply
- Reply with a voice message, round video, location or live location
- Stream and seek through videos. Reply, forward or delete from the media viewer when permitted
- Review Android shares before sending. Crop a photo to a square, rotate it, draw on it or add text. Listen to a voice recording before sending
- Choose Day, Evening or System in Settings → Appearance
- Filter chat search by sender or content type, jump to a date, bookmark messages locally and add a conversation widget to the home screen
- Experimental one-to-one voice and video calls with in-app answering, mute, audio routing, camera controls and an ongoing call notification

### Changed
- More descriptive previews for Telegram message and notification types, with a coverage check against the bundled TDLib schema

## 0.8.4 - 2026-12-20

### Fixed
- Rich Telegram messages show their text in chat, quoted replies, the chat list and notifications. Previously they could appear as “Message”.

## 0.8.3 - 2026-12-20

### Added
- Tap the arrow above stickers to expand or collapse the picker
- Photos, videos and files start with your draft as their caption. Cancelling keeps the original draft. Sending includes the reply and mentions

### Changed
- The reply bar opens and closes smoothly, the camera changes into Send as you type, and reactions pulse when you add them
- The message menu opens from the bubble you tapped. On smaller screens, tap Who reacted to see the names
- The paperclip sits inside the empty message field and fades away as you type. With a draft, open stickers for the paperclip or hold the sticker button to attach directly
- Stickers and attachments slide into the same space below the message field. Switching from the keyboard to stickers keeps the conversation in place

## 0.8.2 - 2026-12-20

### Added
- Long-press a message or album to select it and reply from the top bar

### Changed
- Stickers are to the left of the message field and attachments to the right, with more room to type

### Fixed
- Sending a sticker as a reply now quotes the selected message and keeps any typed draft
- A single animated emoji plays in the chat and shows as the emoji in replies and previews
- Reactions refresh when you scroll back or return to a chat, including on albums. The list of who reacted updates while the menu is open

## 0.8.1 - 2026-11-04

### Added
- Forwarding can hide the sender's name: the messages arrive as if sent by you, without "Forwarded from"; and for photos, videos and files with a caption, leave the captions out (which hides the sender too, as in Telegram)

## 0.8.0 - 2026-11-02

### Added
- Mention people in groups: type @ for the members, matching as you type; a pick puts in their @username, or their name linked to them if they have none
- An incoming Telegram call from someone in the folder rings, with who's calling: Otmgram can't take calls, so it offers to answer in Telegram (if it's installed) or to decline; the ringing stops when the call is answered elsewhere or ends

### Changed
- Search on the chat list finds the folder's chats by name again, as you type, above the messages it finds
- Dates in the chat list (and on a profile's tabs) are day first, such as 23.10.26, whatever the phone's language
- Text put in the input bar (a mention, a draft, a message to edit) leaves the cursor at its end

## 0.7.1 - 2026-10-28

### Changed
- On a profile, the tabs stay at the top while you scroll, and each tab keeps its place: switching back shows it where you left it, without loading it again; a tab opened while scrolled down starts at its top

### Fixed
- A profile's Open chat, Share and Mute no longer break their row on narrower phones or with larger text: they're tiles of equal width, the icon above the label

## 0.7.0 - 2026-10-28

### Added
- Profiles show what was shared in the chat with the person, or in the group: Media, Files, Links and Voice (voice messages and round videos), a tab each with how many; a group's members are a tab too. Photos and videos open full screen, files download and open, links open (YouTube, Instagram and TikTok in the app), voice messages play in place; a long press shows it in the chat

### Changed
- A tap anywhere along a message's row, beside the bubble too, opens its menu, and a long press there selects it: easier with photos and short messages

## 0.6.3 - 2026-10-28

### Changed
- Smoother long chats: a new message, reaction or edit no longer reworks every loaded message, and a playing voice message, the floating date or zooming a photo redraw only what changes
- Round videos and GIFs playing muted no longer decode their sound, and stickers in the picker stay still until you long-press one: less battery, less stutter
- Photos and round videos scrolled past before they finished downloading stop downloading
- A photo with a film is ready sooner in SD: it's read once instead of twice, and picked photos' sizes are read without decoding them
- Map previews let go of their memory when Android runs short, and no longer keep a closed screen in memory while loading
- Notifications resume sooner after leaving the app

## 0.6.2 - 2026-10-28

### Changed
- Less battery and data with Instant notifications: an open chat and the chat list rest while the app is in the background, the connection kept open isn't needlessly reopened, and the minute's wake-up is skipped while the app is on screen or there's no network

### Fixed
- Switching between picked photos in the send preview and tapping a film right away could close the app
- The film preview no longer leaves memory behind when it's closed while a photo is loading, and makes fewer copies of the photo
- The minute's wake-up could go on after Instant notifications were turned off, if Android had closed the app before

## 0.6.1 - 2026-10-28

### Changed
- The send preview's film strip fills in faster: the looks are developed side by side, now that tungsten allows it

## 0.6.0 - 2026-10-28

### Added
- Film looks for photos you send, from tungsten (github.com/ian-te/tungsten): pick None, 800T, 50D, Portra, Ektar, Superia or Tri-X from a strip of your photo in each look, and hold the photo to see it without; the last film you used comes first

## 0.5.1 - 2026-10-28

### Added
- Voice messages: tap or drag on the waveform to jump to that point, and play them at 1×, 1.5× or 2× (the speed is kept for the next ones)

### Changed
- Contacts are shared from a person's profile (Share, then a chat of the folder) instead of from 📎; someone whose number you can't see is shared as their t.me link

### Fixed
- A voice message that had played to its end couldn't be played again

## 0.5.0 - 2026-10-28

### Added
- Who reacted: up to three show by face on the reaction, and the message's menu lists everyone who reacted, with their reaction
- While scrolling a chat, the day of the messages at the top floats above them
- Share a contact: 📎 → Contact lists your Telegram contacts to pick from; a contact received shows as a card, opening their profile

### Changed
- A tap on a message opens its menu, and a long press selects it
- Smoother chat: jumping to a message or to the newest glides there; the message jumped to gets a ring and a little bounce; new messages fade in and push the others up; selecting slides the messages aside; the menu grows in from the message, and opens sooner

## 0.4.1 - 2026-10-27

### Changed
- Search on the chat list finds messages in all the folder's chats, rather than chats by name; a result opens its chat at the message
- A reply to a photo, video, GIF or round video shows a small picture of it, and so does the bar while you write one

## 0.4.0 - 2026-10-27

### Added
- A chat opens where you left it, when you come back to it from the chat list
- In groups, each sender's picture shows beside their messages
- A round video grows while it plays with sound
- Switch between the front and back camera while recording a round video
- Scheduled messages: long-press send to send later (in an hour, this evening, tomorrow morning or a date and time you pick); a bar above the input lists them, to send now, change the time, edit or delete
- Profiles: tap a chat's title, or a sender's picture in a group, for their photo (tap it to page through all of them), status, phone, username, bio and birthday, mute or unmute, and their chat if it's in the folder; a group's shows its description and members
- Mute and unmute a chat with a long press, below Pin; as in Telegram, it applies to all your apps

### Fixed
- Replying in a group to someone's second or later message in a row said "Reply to" the group instead of them
- Group events say who: "Anna added Lea and Tom", "Anna left the group", rather than only "Joined the group"

## 0.3.0 - 2026-10-27

### Changed
- Instant notifications no longer need ntfy: the app stays connected to Telegram in the background, shown by a silent notification, so messages arrive as they're sent. Telegram skipped pushes for minutes after you used the app, so some messages came up to an hour late. Settings ask to let the app run in the background; ntfy's Otmgram topics can be removed there

## 0.2.0 - 2026-10-26

### Added
- Albums show as one bubble, their photos and videos side by side; forwarding, selecting or deleting one takes the whole album

### Changed
- Send photos and videos in SD (smallest), HD (as before) or Original, chosen for each message; the default is in Settings
- Screens change faster: a chat or settings page slides in from the right and back slides it away, and photos, videos and players open over the chat

### Fixed
- Videos sent as they are no longer show blank until opened
- Portrait videos no longer show sideways in Telegram for iPhone

## 0.1.0 - 2026-10-26

The first release. Otmgram shows the chats of one Telegram folder, and nothing else.

### Chats
- Log in with your phone number, the code and your two-step verification password
- Pick the folder after logging in, and change it in Settings
- The folder's private chats and groups, with search by name; pin and unpin chats with a long press
- You show as online while Otmgram is open, as in Telegram's apps

### Messages
- Send, reply, forward (to the folder's chats), edit, delete, react, pin, copy and select several
- Find in a chat, and jump to replied-to, pinned and found messages, however far back
- Drafts are kept, and shared with your other Telegram apps

### Media
- Photos, videos, GIFs, voice messages, round videos, stickers and files, to view and to send
- Photos and videos are made smaller before sending, unless you turn it off for a message
- YouTube, Instagram and TikTok links play inside the app
- Send your location, or share it live for 15 minutes, 1 hour or 8 hours; locations show on a map
- Choose how much downloaded media to keep, or clear it

### Notifications
- Only for the folder's chats, one notification per chat
- Instant through a push app such as ntfy (UnifiedPush), or a check every 15 minutes to 3 hours
- Message text is left out unless you turn it on, and never shows on the lock screen

### Privacy
- The local database is encrypted with a key kept in Android's Keystore
- No analytics, no crash reporting: logs stay on the phone unless you share them
