package io.github.batatinha.spotifast

import androidx.compose.ui.graphics.luminance
import io.github.batatinha.spotifast.ui.CustomTheme
import io.github.batatinha.spotifast.ui.Palette
import io.github.batatinha.spotifast.ui.hex
import io.github.batatinha.spotifast.ui.parseColour
import io.github.batatinha.spotifast.ui.toJson
import org.json.JSONArray
import org.json.JSONObject

/** Versioned, data-only packages. No downloaded code is executed. */
data class MarketPackage(val id: String, val name: String, val author: String,
    val description: String, val kind: String, val payload: String, val version: Int,
    val action: String = "copy") {
    fun json() = JSONObject().put("schema", 1).put("id", id).put("name", name)
        .put("author", author).put("description", description).put("kind", kind)
        .put("payload", payload).put("version", version).put("action", action)

    fun applyTo(base: Palette): Palette = when (kind) {
        "theme" -> CustomTheme.parse(payload).palette
        "snippet" -> {
            val json = base.toJson(name)
            cssProperties(payload).forEach { (key, value) -> json.put(key, value) }
            CustomTheme.parse(json.toString()).palette
        }
        else -> base
    }

    fun render(title: String, artist: String): String {
        fun value(s: String) = if (action == "open_url") java.net.URLEncoder.encode(s, "UTF-8") else s
        return Regex("\\{(title|artist)}").replace(payload) {
            value(if (it.groupValues[1] == "title") title else artist)
        }
    }

    companion object {
        const val MAX_BYTES = 32 * 1024
        val ACTIONS = setOf("copy", "open_url", "export_theme", "export_color_ini", "notes",
            "song_stats", "feature_shuffle", "phrase_playlist", "adblock")

        /**
         * Reads an imported file: a package manifest, or a Spicetify `color.ini`
         * whose sections become one theme package each. [source] is the file's name.
         */
        fun parseFile(text: String, source: String = ""): List<MarketPackage> {
            require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Package exceeds 32 KiB." }
            val trimmed = text.removePrefix("\uFEFF").trim()
            return if (trimmed.startsWith("{")) listOf(parse(trimmed)) else SpicetifyColors.packages(trimmed, source)
        }

        fun parse(text: String): MarketPackage {
            require(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "Package exceeds 32 KiB." }
            val o = JSONObject(text)
            require(o.getInt("schema") == 1) { "Unsupported package schema." }
            fun field(key: String, limit: Int): String = o.getString(key).also {
                require(it.isNotBlank() && it.length <= limit) { "Invalid $key." }
            }
            val id = field("id", 80)
            require(id.matches(Regex("[a-z0-9]+([.-][a-z0-9]+)*"))) { "Invalid package id." }
            val p = MarketPackage(id, field("name", 40), field("author", 80),
                field("description", 500), field("kind", 20), field("payload", 16000), o.getInt("version"),
                o.optString("action", "copy"))
            require(p.version > 0) { "Invalid version." }
            when (p.kind) {
                "theme" -> CustomTheme.parse(p.payload)
                "snippet" -> cssProperties(p.payload)
                "extension" -> {
                    require(p.action in ACTIONS) { "Unsupported extension action." }
                    require(p.payload.length <= 2000) { "Extension template is too long." }
                    require(Regex("\\{[^{}]*}").findAll(p.payload).all {
                        it.value in setOf("{title}", "{artist}")
                    }) { "Supported template fields: {title}, {artist}." }
                    if (p.action == "open_url") {
                        val uri = java.net.URI(p.render("song", "artist"))
                        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null) { "Use an HTTPS URL without credentials." }
                        val authority = p.payload.removePrefix("https://").substringBefore('/').substringBefore('?').substringBefore('#')
                        require('{' !in authority) { "URL host must be fixed." }
                    }
                    if (p.action == "export_color_ini") {
                        // The payload names the color.ini section, so it must be one line without brackets.
                        require(p.payload.length <= 40 && p.payload.none { it in "[]\n\r=;" }) { "Invalid color.ini section name." }
                    }
                }
                else -> error("Unsupported package kind.")
            }
            return p
        }

        /** Only :root colour variables; reject unsupported CSS rather than silently ignoring it. */
        fun cssProperties(css: String): Map<String, String> {
            val body = Regex("\\s*:root\\s*\\{([^{}]*)}\\s*", RegexOption.DOT_MATCHES_ALL)
                .matchEntire(css)?.groupValues?.get(1) ?: error("Use a single :root CSS block.")
            val result = linkedMapOf<String, String>()
            body.split(';').filter { it.isNotBlank() }.forEach { declaration ->
                val m = Regex("\\s*--(accent|background|surface|raised|track|muted|text)\\s*:\\s*(#[0-9a-fA-F]{6}(?:[0-9a-fA-F]{2})?)\\s*")
                    .matchEntire(declaration) ?: error("Unsupported CSS property or colour.")
                require(result.put(m.groupValues[1], m.groupValues[2]) == null) { "Duplicate CSS property." }
            }
            require(result.isNotEmpty()) { "Snippet has no colours." }
            return result
        }

        fun restore(text: String?): List<MarketPackage> = runCatching {
            val a = JSONArray(text ?: "[]")
            (0 until a.length()).mapNotNull { i -> runCatching { parse(a.getJSONObject(i).toString()) }.getOrNull() }
                .distinctBy { it.id }.take(100)
        }.getOrDefault(emptyList())

        val featured: List<MarketPackage> by lazy {
            listOf(
                MarketPackage("spotifast.ocean", "Ocean", "Spotifast", "A deep blue native theme.",
                    "theme", """{"name":"Ocean","accent":"#64D8FF","background":"#071825","surface":"#102C40"}""", 1),
                MarketPackage("spotifast.orange", "Orange accent", "Spotifast", "Change only the accent of your current theme.",
                    "snippet", ":root { --accent: #FF9800; }", 1),
                MarketPackage("spotifast.now-playing", "Copy now playing", "Spotifast", "Copy a song and its artist to the clipboard. From any song's menu.",
                    "extension", "Listening to {title} by {artist}", 1),
                // The seven extensions of rxri/spicetify-extensions, as native actions.
                MarketPackage("spotifast.feature-shuffle", "Feature Shuffle", "CharlieS1103, ported by Spotifast",
                    "Make a private playlist of other songs whose tempo, energy and danceability match a playlist's average. From a playlist's menu. Needs audio features, which Spotify refuses to apps created since November 2024.",
                    "extension", "Feature Shuffle", 1, "feature_shuffle"),
                MarketPackage("spotifast.song-stats", "Song Stats", "CharlieS1103, ported by Spotifast",
                    "See a song's popularity, key, tempo, energy, danceability and other audio features. From any song's menu. Audio features need a Spotify app created before November 2024.",
                    "extension", "Song Stats", 1, "song_stats"),
                MarketPackage("spotifast.wikify", "WikiFy", "CharlieS1103, ported by Spotifast",
                    "Search Wikipedia for a song's artist in your browser. From any song's menu.",
                    "extension", "https://en.wikipedia.org/w/index.php?search={artist}", 1, "open_url"),
                MarketPackage("spotifast.adblockify", "adblockify", "ririxi, ported by Spotifast",
                    "Nothing to block: Spotifast plays no ads, shows no upsell, and already has its own shuffle and queue. Playback still needs Premium.",
                    "extension", "adblockify", 1, "adblock"),
                MarketPackage("spotifast.format-colors-ini", "Format colors", "CharlieS1103, ported by Spotifast",
                    "Copy the current palette as a Spicetify color.ini section, for theme developers. From Library's menu.",
                    "extension", "Spotifast", 1, "export_color_ini"),
                MarketPackage("spotifast.format-colors", "Format colors as JSON", "Spotifast",
                    "Like Format colors, but copies the current palette as a Spotifast theme file. From Library's menu.",
                    "extension", "Current theme", 1, "export_theme"),
                MarketPackage("spotifast.phrase-to-playlist", "Phrase to Playlist", "ririxi, CharlieS1103 and MalTeeez, ported by Spotifast",
                    "Type a phrase and get a private playlist whose song titles spell it, word by word. From Library's menu.",
                    "extension", "Phrase to Playlist", 1, "phrase_playlist"),
                MarketPackage("spotifast.writeify", "Writeify", "CharlieS1103, ported by Spotifast",
                    "Write a private note on any song, kept on this phone. From any song's menu.",
                    "extension", "Song notes", 1, "notes"),
            ).map { parse(it.json().toString()) }
        }
    }
}

/**
 * Spicetify's `color.ini` both ways: FormatColors copies a palette in this
 * format, and theme files written for Spicetify import as native themes.
 * Only colours are read; Spicetify CSS, JavaScript and images are not.
 */
object SpicetifyColors {
    private const val MAX_SECTIONS = 20

    /** The palette as one color.ini section, as FormatColors copies it (no `#`). */
    fun toIni(p: Palette, section: String): String {
        fun h(c: androidx.compose.ui.graphics.Color) = c.hex().removePrefix("#").take(6)
        val pairs = listOf(
            "text" to p.text, "subtext" to p.muted, "main" to p.background, "main-elevated" to p.surface,
            "highlight" to p.raised, "highlight-elevated" to p.raised, "sidebar" to p.surface,
            "player" to p.surface, "card" to p.raised, "shadow" to p.background, "selected-row" to p.muted,
            "button" to p.accent, "button-active" to p.accent, "button-disabled" to p.track,
            "tab-active" to p.raised, "notification" to p.raised, "misc" to p.track,
        )
        val width = pairs.maxOf { it.first.length }
        return buildString {
            append('[').append(section).append("]\n")
            pairs.forEach { (k, v) -> append(k.padEnd(width)).append(" = ").append(h(v)).append('\n') }
            append("notification-error".padEnd(width)).append(" = E22134\n")
        }
    }

    /** `[Section]` to its `key = RRGGBB` colours, in file order. Unreadable values are left out. */
    fun sections(text: String): Map<String, Map<String, String>> {
        val result = linkedMapOf<String, MutableMap<String, String>>()
        var current: MutableMap<String, String>? = null
        text.lineSequence().forEach { raw ->
            val line = raw.substringBefore(';').trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            if (line.startsWith("[") && line.endsWith("]")) {
                val name = line.substring(1, line.length - 1).trim()
                current = if (name.isEmpty() || result.size >= MAX_SECTIONS) null
                    else result.getOrPut(name) { linkedMapOf() }
                return@forEach
            }
            val section = current ?: return@forEach
            val key = line.substringBefore('=', "").trim().lowercase()
            val value = line.substringAfter('=', "").trim().removePrefix("#")
            if (key.isNotEmpty() && value.length == 6 && parseColour(value) != null) section[key] = "#" + value.uppercase()
        }
        return result
    }

    /** Native theme JSON for one section, or null when it lacks `main` or `text`. */
    fun theme(name: String, colours: Map<String, String>): org.json.JSONObject? {
        val main = colours["main"] ?: return null
        val text = colours["text"] ?: return null
        fun first(vararg keys: String) = keys.firstNotNullOfOrNull { colours[it] }
        val dark = (parseColour(main) ?: return null).luminance() < 0.5f
        return org.json.JSONObject().put("name", name.take(40).trim()).put("dark", dark)
            .put("background", main).put("text", text).apply {
                first("button", "button-active", "tab-active")?.let { put("accent", it) }
                first("sidebar", "player", "main-elevated")?.let { put("surface", it) }
                first("card", "main-elevated", "highlight")?.let { put("raised", it) }
                first("button-disabled", "misc")?.let { put("track", it) }
                first("subtext")?.let { put("muted", it) }
            }
    }

    /** Every usable section of a color.ini as a theme package for review. */
    fun packages(text: String, source: String): List<MarketPackage> {
        val file = source.substringBeforeLast('.').ifBlank { "color" }
        val slug = { s: String -> s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "theme" } }
        val result = sections(text).mapNotNull { (section, colours) ->
            val json = theme(section, colours) ?: return@mapNotNull null
            MarketPackage(
                id = "colorini.${slug(file)}.${slug(section)}".take(80).trimEnd('.', '-'),
                name = section.take(40).trim(),
                author = "Imported color.ini",
                description = "Converted from the [$section] section of ${source.ifBlank { "a Spicetify color.ini" }}. Only its colours are used.".take(500),
                kind = "theme",
                payload = json.toString(),
                version = 1,
            )
        }.map { MarketPackage.parse(it.json().toString()) }
        require(result.isNotEmpty()) { "No color.ini section with main and text colours." }
        return result
    }
}

/**
 * Private notes on songs, as Writeify keeps them: one note per song URI,
 * stored only on this phone. The most recently written notes are kept.
 */
object SongNotes {
    const val MAX_NOTE = 2000
    const val MAX_NOTES = 1000

    fun restore(text: String?): Map<String, String> = runCatching {
        val o = org.json.JSONObject(text ?: "{}")
        val result = linkedMapOf<String, String>()
        o.keys().forEach { k -> o.optString(k).take(MAX_NOTE).takeIf { it.isNotBlank() }?.let { result[k] = it } }
        result
    }.getOrDefault(emptyMap())

    fun store(notes: Map<String, String>): String =
        org.json.JSONObject().apply { notes.forEach { (k, v) -> put(k, v) } }.toString()

    /** Sets or, when blank, removes a note; a written note becomes the newest. */
    fun put(notes: Map<String, String>, uri: String, text: String): Map<String, String> {
        val result = LinkedHashMap(notes)
        result.remove(uri)
        val note = text.trim().take(MAX_NOTE)
        if (note.isNotEmpty()) result[uri] = note
        while (result.size > MAX_NOTES) result.remove(result.keys.first())
        return result
    }
}
