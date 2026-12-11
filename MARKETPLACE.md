# Marketplace for Android

Open **Library → ⋮ → Marketplace**. Search the catalogue, filter Themes,
Extensions or CSS snippets, or show only installed packages. The bundled
examples are not installed or enabled by default. Install a theme or snippet,
then explicitly Apply or Enable it. Extensions are off by default: **Enable**
switches one on at once, with no restart, and it appears in the menu where
Spicetify put it (a song's menu, a playlist's ⋮ menu, or Library → ⋮).
**Disable** removes it from that menu at once. An extension that could only
take effect after a restart says so when enabled. Extensions never run in the
background.

This first catalogue is bundled and works offline. Community packages are
shared as JSON files and added with **Import file**. Review the author,
description and action before installing. These fields are supplied by the
author, not verified identities. Importing an existing ID replaces that package.
An updated snippet is disabled until you enable it again.
There is no remote registry, automatic download or automatic update.

- **Ocean:** a native colour theme.
- **Orange accent:** a CSS colour override, disabled until enabled.
- **Copy now playing:** copies a formatted song and artist (song menu).

The seven extensions of
[rxri/spicetify-extensions](https://github.com/rxri/spicetify-extensions),
reimplemented natively:

| Extension | Where it shows | What it does |
|---|---|---|
| **Feature Shuffle** | A playlist's ⋮ menu | Averages the playlist's tempo, energy and danceability, searches Spotify for up to 20 other songs within 5 BPM and 0.15 of that average, and makes a private playlist of them |
| **Song Stats** | A song's menu | Popularity, release date, key, tempo, time signature, loudness and the percentage features |
| **WikiFy** | A song's menu | Opens Wikipedia's search for the artist in the external browser; nothing is sent until it is tapped |
| **adblockify** | Nowhere | Nothing to block: Spotifast plays no ads and shows no upsell, and already has its own shuffle and queue. Playback still needs Premium |
| **Format colors** | Library → ⋮ | Copies the current palette as a Spicetify `color.ini` section (**Format colors as JSON** copies a Spotifast theme file instead) |
| **Phrase to Playlist** | Library → ⋮ | For each word of a phrase, the first song Spotify finds titled exactly that word, in a private playlist; words without one are counted |
| **Writeify** | A song's menu | A private note on the song, kept on this phone; a blank note deletes it |

Song Stats and Feature Shuffle need Spotify's audio features, which Spotify
refuses to apps created since November 2024. With such an app, Song Stats
still shows popularity and release date and says why the rest is missing, and
Feature Shuffle stops with that explanation.

**Import file** also reads a Spicetify theme's `color.ini`. Each section with
`main` and `text` colours becomes a theme package to review and install; its
CSS, JavaScript and images are not used. See
[Creating themes](docs/marketplace-themes.md#spicetify-colorini).

Uninstall removes a package and disables its snippet. Applying a theme creates
a copy under **Theme → Your themes**; that copy remains after uninstall and
can be removed there. Snippets layer over the selected theme in installation
order, with the last enabled package winning for overlapping properties.
Disabling all snippets restores the selected theme without changing it.

Packages are stored in Android's private `view` preferences under
`market_packages`; enabled snippet IDs are stored under `market_snippets`;
enabled extension IDs under `market_extensions`;
song notes under `market_notes`, at most 1,000 notes of 2,000 characters,
the oldest written dropped first. Uninstalling Song notes keeps the notes.
Existing theme preferences remain compatible. At most 100 packages are stored,
each imported file is limited to 32 KiB. Imports read only the selected file,
on an IO dispatcher. Preference writes use Android's asynchronous `apply`.

## Create and share

Read [Creating extensions](docs/marketplace-extensions.md) or
[Creating themes and CSS snippets](docs/marketplace-themes.md).
Copy an installed package from the catalogue to get a starting manifest.
Share your JSON file, or contribute it to `examples/marketplace/` with an
explanation and screenshots in your pull request. Nothing is published or
downloaded automatically.

## Compatibility

This is a native Android API, not a Spicetify runtime. JavaScript extensions,
DOM selectors, custom apps, arbitrary CSS and Spicetify manifests cannot be
imported. iOS and desktop do not yet implement this marketplace.

Package files reference only the native actions in the
[extension guide](docs/marketplace-extensions.md). Packages get no
credentials, filesystem, arbitrary network requests or background hooks; the
Spotify requests Song Stats, Feature Shuffle and Phrase to Playlist make are
the app's own code. old-sidebar (FixEnhance) is not in rxri's manifest and
Spotify's Enhance has no API, so it is not ported. Writeify's notes column in
track lists is not implemented; notes open from the song's menu.
Extending these capabilities requires a native implementation and tests;
installing a package does not unlock Spotify features or remove Premium needs.

## Credits

Feature Shuffle, Song Stats, WikiFy, adblockify, Format colors, Phrase to
Playlist and Writeify are native reimplementations of ideas from [rxri/spicetify-extensions](https://github.com/rxri/spicetify-extensions)
(MIT License, Copyright (c) 2021-2023 CharlieS1103, Copyright (c) 2024 ririxi),
written by CharlieS1103, ririxi and MalTeeez. No JavaScript from that repository is included or run.
