package io.github.batatinha.spotifast

import io.github.batatinha.spotifast.ui.CustomTheme
import io.github.batatinha.spotifast.ui.Palette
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
                    require(p.action in setOf("copy", "open_url", "export_theme")) { "Unsupported extension action." }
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
                MarketPackage("spotifast.now-playing", "Copy now playing", "Spotifast", "Copy the current song and artist to the clipboard when you tap Run.",
                    "extension", "Listening to {title} by {artist}", 1),
                MarketPackage("spotifast.wikify", "Artist Wikipedia", "Spotifast", "Inspired by Wikify. Search Wikipedia for the current artist in your browser when you tap Run.",
                    "extension", "https://en.wikipedia.org/w/index.php?search={artist}", 1, "open_url"),
                MarketPackage("spotifast.format-colors", "Export theme colours", "Spotifast", "Inspired by FormatColors. Copy the current native palette as a reusable Spotifast theme.",
                    "extension", "Current theme", 1, "export_theme"),
            ).map { parse(it.json().toString()) }
        }
    }
}
