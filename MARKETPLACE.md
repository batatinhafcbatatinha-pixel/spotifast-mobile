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

Uninstall removes a package and disables its snippet. Applying a theme creates
a copy under **Theme → Your themes**; that copy remains after uninstall and
can be removed there. Snippets layer over the selected theme in installation
order, with the last enabled package winning for overlapping properties.
Disabling all snippets restores the selected theme without changing it.

Packages are stored in Android's private `view` preferences under
`market_packages`; enabled snippet IDs are stored under `market_snippets`.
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
Extending these capabilities requires a native implementation and tests;
installing a package does not unlock Spotify features or remove Premium needs.
