# Spotifast for Android

An Android port of Spotifast: a small Spotify client with a Rust core and a
native Jetpack Compose interface. **Playback needs Spotify Premium**, except
in the [free mode](../docs/free-mode.md), where the Spotify app on the phone
plays and Spotifast controls it.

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
- Home: recently played, Spotify's mixes in your library, your top
  artists, your playlists and podcasts
- Shuffle is Spotifast's own: every song once, those you have never heard
  first and those heard longest ago next (from this phone's play log), so
  a playlist does not open with the same songs each time; songs by one
  artist or from one album are spread apart
- Block songs and artists on this phone: greyed out, left out of what
  plays, and skipped if something else starts them; unblock from your
  profile. Replace an artist's photo on this phone
- Podcasts: saved shows in the library, with their episodes
- On this phone: the music stored on the phone, played with Android's
  own player; change how a song's title, artist, album and cover show
  (the file is left as it is). Spotify's API refuses local files in
  playlists and in its queue, so these songs stay in their own list
- Now Playing: like, lyrics from Spotify timed to the song, the queue,
  Spotify Connect devices to play on, a sleep timer, radio, share
- Playlists: reorder songs, save a sorted order as the playlist's own
  (Spotify then dates every song today, so the app asks first), start a
  radio, share, export as CSV; the whole library exports as JSON.
  Albums can be saved. A "Never heard" filter uses the play log
- Your own stars and tags on songs and albums, kept on this phone, with
  filters for them; play counts from the play log on each song row, and
  a "Most played" sort
- Smart playlists: rules over Liked Songs (artist, years, never heard,
  plays, stars, tag) written to Spotify as a private playlist and
  refreshed once a day when the app opens
- New releases from the artists you follow, newest first; your history;
  liked songs in none of your playlists; which of your playlists hold a
  song; remove duplicates (the same URI only; other versions stay); like
  every song of an album or playlist; save the queue as a playlist;
  import a playlist from M3U or CSV (each song looked up in Spotify)
- "Tired of this song" leaves a song out for 7, 30 or 90 days; albums to
  listen to later, and a random album on Home
- The sleep timer fades out over its last 30 seconds and can stop after
  a number of songs
- Folders on this phone group playlists, each with its own name and
  picture (Spotify does not let apps edit its own folders). Select
  playlists, a folder or the whole library to shuffle them together
- Play next: right after the song playing when Spotifast handed the
  player its list (the list reloads, the song carries on); otherwise into
  Spotify's queue. Shuffle by genre keeps one genre's songs together
- Saved albums filter by decade and by their artist's genre; search
  narrows by years and genre and can leave out live, remastered and
  deluxe takes. A song's credits, from Spotify's own clients
- Remove a song from every playlist that holds it; add an artist's
  whole discography to a playlist; save your top songs of a period as a
  playlist; each playlist and album shows its total time and the time
  left while it plays, and the queue its time left
- Bells: an artist's tells you of new releases, a playlist's of new
  songs, checked about twice a day with the phone's own job scheduler
- Choices in the library menu: hide podcasts and audiobooks everywhere,
  skip explicit songs, private listening (nothing goes to the history,
  and plays can be removed from it). A full screen view of the cover
- Android Auto lists Liked Songs, your playlists and saved albums; a home
  screen widget shows the song with previous, play and next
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
- Small on storage: no audio or image cache on disk. Spotify's Web API
  answers are kept, at most 25 MB, so the installed app and everything it
  stores stay under 50 MB: a recent answer opens a screen without asking
  Spotify (the library and playlists for 15 minutes, artists and albums
  for a day), and when Spotify refuses (a 429 rate limit) or the network is
  down the last answer is shown instead of an error. Changes made in the
  app drop what they touch at once; **Refresh** asks Spotify again. The
  library as last loaded is also kept, and all of it is deleted on sign-out
- Updates from this repository's GitHub releases: once per launch the app
  asks GitHub's API for the newest `mobile-v*` release, says when a newer
  one is out, and puts **Update to <version>** at the top of the ⋮ menu in
  Your Library (with a dot on the ⋮). Tapping it downloads the APK for the
  phone's architecture, checks it against the release's `SHA256SUMS.txt`
  and opens Android's install prompt; the first time, Android asks to allow
  Spotifast to install apps. **Check for updates** in the same menu asks
  again. Android installs it only if it is signed with the same key as the
  installed app, so a build signed with another computer's debug key has to
  be uninstalled once first

Not possible: offline downloads (librespot cannot), reordering Spotify's
queue (the Web API can only add to it), changing the profile's name or
picture. Removing a song removes every copy of that exact song from the
playlist, as the Web API does; other versions of it stay.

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
