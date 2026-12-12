# Creating marketplace themes and CSS snippets

Themes use the existing [Spotifast theme format](../THEMES.md). Wrap the theme
JSON as a string in a package manifest:

```json
{
  "schema": 1,
  "id": "yourname.violet",
  "version": 1,
  "name": "Violet",
  "author": "Your name",
  "description": "A dark theme with a violet accent.",
  "kind": "theme",
  "payload": "{\"name\":\"Violet\",\"dark\":true,\"accent\":\"#CBA6F7\"}"
}
```

Import the file in **Library → ⋮ → Marketplace**, install, then Apply theme.
It creates a regular custom theme, which you can edit, export or remove in
the existing Theme dialog. Test light and dark palettes and readable text
contrast before sharing.

## CSS snippets

A snippet changes selected colours while keeping the rest of the current theme.
Use the same manifest fields with `kind` set to `snippet`:

```json
{
  "schema": 1,
  "id": "yourname.orange",
  "version": 1,
  "name": "Orange accent",
  "author": "Your name",
  "description": "An orange accent over any theme.",
  "kind": "snippet",
  "payload": ":root { --accent: #FF9800; }"
}
```

Install, then Enable. Disable restores the underlying theme. Snippets are
off by default and can be combined; installation order resolves conflicts.

Only one `:root` block is supported, containing these variables:
`--accent`, `--background`, `--surface`, `--raised`, `--track`, `--muted`,
`--text`. Values must be `#RRGGBB` or `#RRGGBBAA`.
Unsupported selectors, properties, comments, imports, URLs, animations and
duplicate variables are rejected. This is a deliberately small native colour
adapter, not a general CSS engine. Existing Spicetify CSS needs a manual port.

## Spicetify color.ini

A Spicetify theme's `color.ini` can be imported as it is with **Import file**.
Every section (`[Base]`, `[Dark]`, ...) that sets `main` and `text` becomes a
theme package named after the section, and the review lists them all before
installing. Colours are mapped as follows; a missing key keeps Spotifast's
default for that role:

| Spotifast | color.ini (first one present) |
|---|---|
| `background` | `main` |
| `text` | `text` |
| `muted` | `subtext` |
| `accent` | `button`, `button-active`, `tab-active` |
| `surface` | `sidebar`, `player`, `main-elevated` |
| `raised` | `card`, `main-elevated`, `highlight` |
| `track` | `button-disabled`, `misc` |

A theme is dark when `main` is dark. Values must be six hex digits, with or
without `#`; `${xrdb:...}` references and other values are skipped. At most 20
sections are read. The theme's `user.css`, JavaScript and images are not used.
The **Copy as color.ini** extension writes the reverse, so a palette can go
back to Spicetify.

Use **Copy** on an installed package to share its manifest. Include your own
stable ID and increment the version for updates. See the
[extension guide](marketplace-extensions.md) for shared manifest limits and
the [marketplace overview](../MARKETPLACE.md) for installation and storage.
