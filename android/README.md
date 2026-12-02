# Spotifast for Android

An Android port of Spotifast: a small Spotify client with a Rust core and a
native Jetpack Compose interface. **Playback needs Spotify Premium.**

> Experimental, personal fork. Not affiliated with the upstream project
> (which supports desktop only) or with Spotify.

## How it is built

```
android/
├── core/   Rust: sign-in, Web API, librespot playback (cdylib, JNI)
└── app/    Kotlin: Compose UI, Media3 session, foreground playback service
```

- **core** reuses the desktop app's `src/auth.rs` unchanged (PKCE sign-in with
  a loopback redirect) and the same patched librespot. It exposes a small JNI
  surface, `io.github.batatinha.spotifast.Native`, that trades JSON strings.
  Audio goes through rodio/cpal, which plays with AAudio.
- **app** is the interface and everything Android-specific: a
  `MediaSessionService` with a Media3 `SimpleBasePlayer` that mirrors the
  core's state, so the media notification, lock screen, Bluetooth and headset
  controls work and music keeps playing in the background. It also handles
  audio focus and pauses when headphones are unplugged.

## Features

- Library: Liked Songs, your playlists, saved albums. With playback set
  up, the list comes from Spotify's own library list (the rootlist), so
  playlists shared with you by invitation show too, not only the ones the
  Web API lists
- Playlists: create, rename, change the description and cover, make
  public or private, delete; long-press to select several and remove them
  from the library at once. Undo brings back what was just removed
- Songs: add one, a selection, or a whole playlist or album to one or more
  playlists or Liked Songs (songs already there are left out, as in
  Spotify's apps), or remove them from a playlist you can edit;
  long-press to select several
- Artists: popular songs (five, or all ten), then their albums, singles
  and EPs, and the releases they appear on, one tab each; follow and
  unfollow. The artist's name on Now Playing opens their page
- Your profile: your picture and name, the public playlists you made
  (what others see on your Spotify profile) and the artists you follow.
  Spotify lets only its own apps change the name and picture
- Search: songs, artists, albums, playlists
- Playback on the phone through Spotify Connect: play, pause, skip, seek,
  shuffle, repeat, add to queue; the phone shows up as a Connect device
  other Spotify apps can control
- Take over what is playing on another device
- Mini player, a Now Playing screen, and the system media notification
- Sort and filter the library: recently added, recently played, name,
  creator, number of songs; show only playlists, albums, your own or
  Spotify's
- Sort and filter songs: recently added, title, artist, album, length,
  release date; filter by text, length, and hide explicit songs. Playing a
  sorted or filtered list plays it in the order shown
- Themes: follows the phone's dark or light mode by default; dark, light
  and AMOLED black with an accent colour; a dynamic theme coloured by the
  cover playing; and presets after popular Spicetify themes (Catppuccin
  Mocha and Latte, Dracula, Nord, Gruvbox, Fluent, Comfy, Throwback) plus
  80s synthwave, 90s vaporwave, Terminal, Cyberpunk, Coffee and Rose;
  and your own, imported from a JSON file or pasted (see
  [THEMES.md](../THEMES.md))
- Stats: your most played artists, songs and albums over the last 7 days,
  4 weeks, 6 months and year. Spotify ranks the last three; it has no
  album ranking, so albums are ranked from your top songs. The last 7 days
  are counted from the songs played on this phone and the plays Spotify
  reports from your other devices, kept in the app's private files and
  deleted on sign-out. Spotify tells apps only its last 50 plays, read each
  time the app or the Stats tab opens, so plays elsewhere are all counted
  when the app is opened at least every 50 songs
- Small and constant on storage: no audio or image cache on disk

Not yet: offline downloads (librespot cannot), lyrics, podcasts browsing,
reordering songs in a playlist, Android Auto browsing. Removing a song
removes every copy of it from the playlist, as the Web API does.

## Getting started

1. In the [Spotify developer dashboard](https://developer.spotify.com/dashboard),
   create an app with **Web API** ticked and the redirect URI
   `http://127.0.0.1:8989/login`. A Client ID already made for desktop
   Spotifast works too.
2. Open the app, paste the Client ID and sign in.
3. Tap **Set up playback here** and approve playback in the browser.

## Building

Requirements: Rust (the version in `../rust-toolchain.toml`), the Android
targets, [cargo-ndk](https://github.com/bbqsrc/cargo-ndk), the Android SDK
(platform 36) and NDK, and a JDK 17 or newer.

```sh
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk
export ANDROID_NDK_HOME=/path/to/Android/Sdk/ndk/<version>

cd android
./gradlew assembleRelease      # builds the Rust core first (cargoBuild)
./gradlew assembleDebug -PskipRust   # reuse the libraries already built
```

The APKs land in `app/build/outputs/apk/`. Release builds are signed with
the debug key for sideloading.

### Releases

One release carries both phones. Write what changed in
`.github/release-notes/<version>.md`, set the same version in
`app/build.gradle.kts` and `ios/project.yml`, then push a tag
`mobile-v<version>`: the Release workflow builds the APKs and the .ipa and
publishes them together, with that file as the description.
