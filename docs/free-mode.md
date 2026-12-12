# Free mode: play through the Spotify app

Spotifast's own player is librespot, and Spotify serves its audio to Premium
accounts only. Spotify plays Free accounts in its own apps, with ads, and
does not hand that audio to other apps. So with a Free account, Spotifast
controls the **Spotify app installed on the phone** with Spotify's official
[App Remote SDK](https://github.com/spotify/android-sdk): you browse, search
and pick in Spotifast, and the Spotify app plays, with its ads, its
notification and its lock screen controls.

Nothing here gets around Spotify's rules: the Spotify app decides what a
Free account may do.

## What a Free account can do

| | Free | Premium in the free mode |
|---|---|---|
| Play a playlist, album or artist (Liked Songs where the Spotify app accepts it) | Yes, shuffled by Spotify | Yes, in order or shuffled |
| Play one chosen song or a sorted list | No: Spotifast plays the whole list instead | Yes, the rest of the list is queued (50 songs) |
| Pause, next, previous, seek | As the Spotify app allows (Free has limited skips) | Yes |
| Radio, volume, other devices | No | No: use this phone's own player |
| Library, search, playlists, marketplace extensions | Yes | Yes |

With Premium, tapping a row starts at that occurrence, even if the same
song appears twice. Spotifast skips local and unavailable rows and queues
up to 50 other loaded songs in display order, wrapping at the end.

Sign-in, the library and everything that reads Spotify's Web API work as
before. Song Stats and Feature Shuffle still depend on Spotify's audio
features, which Spotify refuses to apps created after November 2024.

## Turning it on

- On a Free account, the **Play music on this phone** card offers
  **Play through the Spotify app**.
- On any account, Library, then the ⋮ menu, has **Play through the Spotify
  app**. Untick it to go back to this phone's own player.

The Spotify app must be installed and signed in. The first time, it asks you
to allow Spotifast.

## Set up the app in Spotify's dashboard

Spotify lets an app control the Spotify app only when the app is listed in
the [developer dashboard](https://developer.spotify.com/dashboard). In the app
you made for Spotifast (the one whose Client ID you pasted), open
**Settings**, **Edit**, tick **Android** and add under **Android packages**:

- **Package name**: `io.github.batatinha.spotifast` (debug builds add
  `.debug`).
- **SHA-1 fingerprint** of the key the APK is signed with.

Spotifast shows both, with Copy buttons, when the Spotify app turns it away.
The redirect URI stays `http://127.0.0.1:8989/login`.

A Free account can't create a dashboard app: Spotify asks for Premium on the
account that registers. Whoever made the app adds your Spotify email under
**User Management** (up to five people in Development Mode), and you sign in
to Spotifast with that app's Client ID.

## How it works

`SpotifyApp.kt` connects with the listener's own Client ID and turns the
player commands Spotifast already sends (`load`, `toggle`, `next`, `seek`,
`shuffle`, `repeat`, `queue`) into App Remote calls; `Playback` sends them
there while the mode is on. The Spotify app's state comes back in the same
JSON shape as the Rust core's, so the Now Playing screen, the widget and
play history work unchanged. Spotifast's own media session stays idle so it
never takes the audio focus from the Spotify app.

## Credits

Spotify App Remote SDK 0.8.0, Copyright (c) 2015-2018 Spotify AB, Apache
License 2.0, kept in `android/app/libs/` because Spotify doesn't publish it
to Maven. Its notice is in `android/app/libs/NOTICE-spotify-app-remote.txt`.
Gson (Apache 2.0) is its JSON mapper.
