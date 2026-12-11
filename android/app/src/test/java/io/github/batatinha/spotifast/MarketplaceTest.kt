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
}
