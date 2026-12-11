# Marketplace for Android

Open **Library → ⋮ → Marketplace**. Search the catalogue, filter Themes,
Extensions or CSS snippets, or show only installed packages. The bundled
examples are not installed or enabled by default. Install a package, then
explicitly Apply, Enable or Run it. Extensions never run in the background.

This first catalogue is bundled and works offline. Community packages are
shared as JSON files and added with **Import file**. Review the author,
description and action before installing. These fields are supplied by the
author, not verified identities. Importing an existing ID replaces that package.
An updated snippet is disabled until you enable it again.
There is no remote registry, automatic download or automatic update.

- **Ocean:** a native colour theme.
- **Orange accent:** a CSS colour override, disabled until enabled.
- **Copy now playing:** copies a formatted song and artist.
- **Artist Wikipedia:** a native equivalent of Wikify, opening Wikipedia
  search in the external browser. The artist name is sent to Wikipedia only
  when Run is pressed. It does not embed the website.
- **Export theme colours:** inspired by FormatColors, copies the current
  palette as Spotifast theme JSON, including active colour snippets.
- **Copy as color.ini:** FormatColors' own output, the current palette as a
  Spicetify `color.ini` section, for theme developers working on both.
- **Song notes:** a native equivalent of Writeify. Run opens a private note
  on the playing song; Save keeps it on this phone and a blank note deletes it.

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

The initial extension API supports explicit clipboard actions and HTTPS links.
It provides no credentials, filesystem, arbitrary network requests, Spotify
API calls or background hooks. Song Stats, Feature Shuffle, PhraseToPlaylist,
old-sidebar and adblockify are not implemented or advertised as compatible.
Writeify's notes column in track lists is not implemented; notes are opened
from the marketplace card for the playing song.
Extending these capabilities requires a native implementation and tests;
installing a package does not unlock Spotify features or remove Premium needs.

## Credits

The Wikify, FormatColors and Writeify packages are native reimplementations
of ideas from [rxri/spicetify-extensions](https://github.com/rxri/spicetify-extensions)
(MIT License, Copyright (c) 2021-2023 CharlieS1103, Copyright (c) 2024 ririxi),
written by CharlieS1103. No JavaScript from that repository is included or run.
