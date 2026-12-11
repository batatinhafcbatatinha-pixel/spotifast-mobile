package io.github.batatinha.spotifast

import io.github.batatinha.spotifast.ui.CustomTheme
import org.junit.Assert.*
import org.junit.Test

class MarketplaceTest {
    private val copy = MarketPackage.featured.first { it.action == "copy" && it.kind == "extension" }
    private val wiki = MarketPackage.featured.first { it.action == "open_url" }

    @Test fun packagesRoundTrip() {
        MarketPackage.featured.forEach { assertEquals(it, MarketPackage.parse(it.json().toString())) }
    }

    @Test fun snippetsPreserveUnspecifiedColours() {
        val base = CustomTheme.parse("""{"name":"Light","dark":false}""").palette
        val result = MarketPackage.featured.first { it.kind == "snippet" }.applyTo(base)
        assertEquals(base.background, result.background)
        assertEquals(base.font, result.font)
        assertFalse(result.dark)
        assertNotEquals(base.accent, result.accent)
    }

    @Test fun rejectsUnsupportedCssAndDuplicateProperties() {
        listOf("body { color: red; }", ":root { --accent: url(https://example.com); }",
            ":root { --accent: #FF0000; --accent: #FFFFFF; }", ":root {}",
            "@import 'evil'; :root { --accent: #FFFFFF; }", ":root { --unknown: #FFFFFF; }")
            .forEach { css -> assertThrows(Exception::class.java) { MarketPackage.cssProperties(css) } }
    }

    @Test fun validatesSchemaKindAndSize() {
        for ((key, value) in listOf("schema" to 2, "version" to 0, "kind" to "javascript", "id" to "../file", "action" to "eval")) {
            assertThrows(Exception::class.java) { MarketPackage.parse(copy.json().put(key, value).toString()) }
        }
        assertThrows(Exception::class.java) { MarketPackage.parse(" ".repeat(MarketPackage.MAX_BYTES + 1)) }
    }

    @Test fun onlyHttpsFixedHostsWithoutCredentials() {
        listOf("javascript:alert(1)", "file:///tmp/test", "https://user:secret@example.com/", "https://{artist}.com/")
            .forEach { url -> assertThrows(Exception::class.java) { MarketPackage.parse(wiki.json().put("payload", url).toString()) } }
    }

    @Test fun substitutionsCannotInjectUrlParametersOrOtherPlaceholders() {
        assertTrue(wiki.render("ignored", "A&B #é").contains("A%26B+%23%C3%A9"))
        assertEquals("Listening to {artist} by Actual", copy.render("{artist}", "Actual"))
    }

    @Test fun brokenStoredEntryDoesNotDiscardOtherPackages() {
        val stored = "[{},${copy.json()},${wiki.json()}]"
        assertEquals(listOf(copy, wiki), MarketPackage.restore(stored))
        assertTrue(MarketPackage.restore("bad JSON").isEmpty())
    }

    private val ini = """
        ; A Spicetify theme with two schemes
        [Base]
        text               = FFFFFF
        subtext            = B3B3B3
        main               = 121212
        sidebar            = 000000
        card               = 282828
        button             = 1DB954
        button-disabled    = 535353
        [Light] ; comments after a section are ignored
        text     = #000000
        main     = FAFAFA
        button   = ${'$'}{xrdb:color1}
        [Broken]
        text     = FFFFFF
    """.trimIndent()

    @Test fun colorIniSectionsBecomeThemePackages() {
        val packages = MarketPackage.parseFile(ini, "Sleek color.ini")
        assertEquals(listOf("Base", "Light"), packages.map { it.name })
        assertEquals(listOf("colorini.sleek-color.base", "colorini.sleek-color.light"), packages.map { it.id })
        assertTrue(packages.all { it.kind == "theme" })
        val base = CustomTheme.parse(packages[0].payload).palette
        assertTrue(base.dark)
        assertEquals(CustomTheme.parse("""{"name":"x","accent":"#1DB954","background":"#121212","surface":"#000000","raised":"#282828","track":"#535353","muted":"#B3B3B3","text":"#FFFFFF"}""").palette, base)
        val light = CustomTheme.parse(packages[1].payload).palette
        assertFalse(light.dark)
        packages.forEach { assertEquals(it, MarketPackage.parse(it.json().toString())) }
    }

    @Test fun colorIniWithoutUsableSectionsIsRejected() {
        assertThrows(Exception::class.java) { MarketPackage.parseFile("[Only]\ntext = FFFFFF", "x.ini") }
        assertThrows(Exception::class.java) { MarketPackage.parseFile("not a theme", "x.ini") }
    }

    @Test fun manifestsStillImportThroughParseFile() {
        assertEquals(listOf(copy), MarketPackage.parseFile("\uFEFF" + copy.json().toString()))
    }

    @Test fun colorIniExportRoundTrips() {
        val palette = CustomTheme.parse("""{"name":"Violet","dark":true,"accent":"#CBA6F7"}""").palette
        val text = SpicetifyColors.toIni(palette, "Spotifast")
        assertTrue(text.startsWith("[Spotifast]\n"))
        assertTrue(text.lines().any { it.matches(Regex("button\\s+= CBA6F7")) })
        assertFalse(text.contains('#'))
        val back = CustomTheme.parse(MarketPackage.parseFile(text, "export.ini").single().payload).palette
        assertEquals(palette.copy(font = null), back)
    }

    @Test fun colorIniSectionNamesCannotBreakTheFile() {
        val ini = MarketPackage.featured.first { it.action == "export_color_ini" }
        listOf("A]\n[B", "x=y", "a;b").forEach { name ->
            assertThrows(Exception::class.java) { MarketPackage.parse(ini.json().put("payload", name).toString()) }
        }
    }

    @Test fun songNotesKeepTheNewestAndDropBlankOnes() {
        var notes = SongNotes.put(emptyMap(), "spotify:track:a", "  first  ")
        assertEquals("first", notes["spotify:track:a"])
        notes = SongNotes.put(notes, "spotify:track:a", "   ")
        assertTrue(notes.isEmpty())
        repeat(SongNotes.MAX_NOTES + 5) { notes = SongNotes.put(notes, "spotify:track:$it", "n$it") }
        assertEquals(SongNotes.MAX_NOTES, notes.size)
        assertFalse("spotify:track:0" in notes)
        assertEquals(notes, SongNotes.restore(SongNotes.store(notes)))
        assertEquals(SongNotes.MAX_NOTE, SongNotes.put(emptyMap(), "u", "x".repeat(5000))["u"]!!.length)
        assertTrue(SongNotes.restore("bad JSON").isEmpty())
    }
}
