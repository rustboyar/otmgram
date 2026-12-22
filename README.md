# Otmgram

An Android app that shows the chats of **one Telegram folder**, and nothing else: no other
chats, no channels, no stories. Put the people who matter in a folder, and spend less time
on everything else.

Otmgram is an unofficial app that uses the Telegram API. It isn't made or endorsed by
Telegram.

## What it does

- Chats and groups from the folder you pick, with search through all their messages; pin chats in the folder, mute and unmute them
- Text, replies, forwards (within the folder), edits, deletions, reactions, pinned messages, find in chat
- Photos, videos, GIFs, voice messages, round videos, stickers and files, to view and to send; photos and videos go in SD, HD or as they are
- Film looks for the photos you send (800T, 50D, Portra, Ektar, Superia, Tri-X), from
  [tungsten](https://github.com/ian-te/tungsten) by Ian Te
- YouTube, Instagram and TikTok links play inside the app
- Send your location or share it live, and see others' on a map
- Notifications only for the folder's chats: instant, over a connection kept open in the
  background (no Google services needed), or a regular check
- Message text in notifications is off unless you turn it on, and never on the lock screen

## New in 0.9.0

- Polls and quizzes with results, checklists (mark tasks with Telegram Premium and permission), inline custom emoji and selected text in replies
- Video streaming with seeking, photo edits, voice previews and a share target in Android
- Day, Evening and System in Settings → Appearance
- Search by sender or attachment type, jump to a date, bookmark a message on this device or put a conversation on the home screen
- Experimental one-to-one voice and video calls for people in the selected folder. Video calls show a private camera preview before you dial. Use Instant notifications for background ringing. Open the alert to answer, or decline from the notification. Carrier connectivity and audio/video timing still need testing on physical phones.

The app stays within one folder and excludes channels, stories, secret chats, multiple
accounts, contact management and starting new chats. Changes are listed in [CHANGELOG.md](CHANGELOG.md).

## Install

Android 10 or newer, on a 64-bit ARM phone (nearly all phones from the last years).

- **[Obtainium](https://obtainium.imranr.net)**: add `https://github.com/rustboyar/otmgram`,
  and it installs each new release as it comes out.
- **By hand**: download `otmgram-X.Y.Z.apk` from
  [Releases](https://github.com/rustboyar/otmgram/releases) and open it.

Releases are signed with this certificate (SHA-256), which tools such as
[AppVerifier](https://github.com/soupslurpr/AppVerifier) can check:

```
25:A0:1A:D6:BB:F2:C8:80:19:55:A9:07:48:76:5D:D8:EF:C6:FF:8D:52:0E:98:AF:7F:FB:92:B2:16:E0:C5:3D
```

Log in with your Telegram phone number, then pick the folder. Folders are made in
Telegram's own apps (Settings → Chat Folders). For instant notifications, choose Instant in
Otmgram's settings, and allow it to run in the background when it asks.

## Privacy

Otmgram has no analytics, no ads and no crash reporting. It connects to:

- **Telegram**, for everything to do with your account
- **Your call partner** when Telegram allows a direct connection. A direct connection can expose your IP address to the other participant
- **[OpenFreeMap](https://openfreemap.org)**, for map tiles when a location is shown; message
  previews load only city-level tiles, so the server learns just the rough area
- **YouTube, Instagram or TikTok**, only when you tap a link to play it

The optional conversation widget displays the chosen chat title on the home screen. Bookmarks store message IDs locally. Signing out clears both settings.

Its database is encrypted with a key kept in Android's Keystore. Logs stay on the phone,
without message text or names, until you share them from Settings. More in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md#security).

## Build it yourself

Follow the [setup guide](docs/SETUP.md) to build on Linux, configure your Telegram
credentials and run Otmgram on a phone or emulator. See [development notes](docs/DEVELOPMENT.md)
for day-to-day checks and releases.

## Contributing

Bug reports and ideas are welcome as issues. Otmgram is meant to stay small, so before
building a feature, open an issue to talk about it. Security problems: see
[SECURITY.md](SECURITY.md).

## License

Otmgram is free software under the [GNU General Public License v3.0 or later](LICENSE).
It bundles the Fraunces and Inter fonts, under the [SIL Open Font License](licenses/),
[tungsten](https://github.com/ian-te/tungsten)'s film looks (MIT, [licenses/](licenses/)), and
builds on [TDLib](https://github.com/tdlib/td) (Boost Software License).

Otmgram includes [NTgCalls 4.0.0-rc02](https://github.com/pytgcalls/ntgcalls/tree/v4.0.0-rc02)
for one-to-one calls. See the [LGPL v3](licenses/NTgCalls-LGPL-3.0.txt) and
[third-party notices](licenses/NTgCalls-THIRD-PARTY-NOTICES.md).
