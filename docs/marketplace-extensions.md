# Creating a Spotifast extension

An extension is a declarative JSON package naming an action the native
Android app performs. It is off until the user presses **Enable**; then it
appears at once in a song's menu, a playlist's menu or Library → ⋮, depending
on the action, and **Run** in the marketplace runs it on the playing song.
No JavaScript executes.
Start with this file, save it as `now-playing.json`, then use
**Library → ⋮ → Marketplace → Import file**. Review and install it, press
Enable, play a song, and press Run, or pick it from any song's menu. The
result is copied to the clipboard.

```json
{
  "schema": 1,
  "id": "yourname.now-playing",
  "version": 1,
  "name": "My now playing",
  "author": "Your name",
  "description": "Copy a short message about the current song.",
  "kind": "extension",
  "action": "copy",
  "payload": "Now playing: {title} by {artist}"
}
```

Use a stable lowercase ID with dots or hyphens, up to 80 characters.
Increment the positive integer `version` when sharing a new version.
The schema is always `1`. Names are limited to 40 characters, authors to
80 and descriptions to 500. Files must fit in 32 KiB and extension payloads
in 2,000 characters. Importing the same ID replaces the installed package,
including its action; the app asks the user to review it each time.

## Available actions

| Action | Payload | Result |
|---|---|---|
| `copy` | Text with optional `{title}` and `{artist}` | Copies the substituted text; requires a current song |
| `open_url` | An HTTPS URL with a fixed host | Opens the external browser; requires a current song |
| `export_theme` | Nonempty description, such as `Current theme` | Copies the effective palette as native theme JSON |
| `export_color_ini` | A section name, up to 40 characters without `[`, `]`, `=`, `;` or line breaks | Copies the effective palette as a Spicetify `color.ini` section |
| `notes` | Nonempty label, such as `Song notes` | Opens a private note on the current song, kept on the phone; requires a current song |
| `song_stats` | Nonempty label | Shows the song's popularity and audio features |
| `feature_shuffle` | Nonempty label | From a playlist's menu, makes a private playlist of songs with similar audio features |
| `phrase_playlist` | Nonempty label | Asks for a phrase and makes a private playlist that spells it |
| `adblock` | Nonempty label | Nothing; says there are no ads to block |

For a Wikipedia-style extension, set `action` to `open_url` and `payload` to
`https://en.wikipedia.org/w/index.php?search={artist}`. Substituted values are
URL-encoded; hosts cannot contain placeholders, and URLs cannot contain
credentials. The destination is shown on the package card. The browser
contacts that destination only after Run. Choose query-string placeholders
for search URLs. No browser is embedded in Spotifast.

Only `{title}` and `{artist}` are recognized. There are no loops, executable
expressions, callbacks or hidden permissions. Exporting colours works without
a playing song. All extensions that use `notes` share the same notes. Extension installation itself has no effect on playback.

## Test and publish

1. Import your file and inspect the displayed name, author and action.
2. Run it with song titles containing spaces, accents and `&`.
3. Check the empty-player case and uninstall it.
4. Share the file with instructions, or submit it under
   `examples/marketplace/` with your own stable ID. Do not include credentials.

The catalogue is local in this version. Sharing a file does not add it to
everyone else's catalogue. A new native action needs app code and regression
tests before creators can reference it in their manifests.
