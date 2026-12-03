package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Test

class ImportM3uTest {
    @Test
    fun readsExtinfFileNamesAndWindowsLineEnds() {
        val m3u = listOf(
            "\uFEFF#EXTM3U",
            "#EXTINF:207,Radiohead - Karma Police",
            "/music/Radiohead/OK Computer/06 Karma Police.mp3",
            "#EXTINF:311,Kanye West - Stronger",
            "C:\\Music\\Kanye\\Stronger.flac",
            "Pink Floyd - Comfortably Numb.mp3",
            "#EXTINF:-1,Tim Maia - Não Quero Dinheiro",
            "tim.mp3",
            "beabadoobee - Glue Song.m4a",
        ).joinToString("\r\n")
        assertEquals(
            listOf(
                ImportedTrack("Karma Police", "Radiohead"),
                ImportedTrack("Stronger", "Kanye West"),
                ImportedTrack("Comfortably Numb", "Pink Floyd"),
                ImportedTrack("Não Quero Dinheiro", "Tim Maia"),
                ImportedTrack("Glue Song", "beabadoobee"),
            ),
            parseImport(m3u),
        )
    }
}

class LimitedUntilTest {
    @Test
    fun readsWhenARefusalEnds() {
        assertEquals(1796245039L, limitedUntil("Spotify: Too many requests (until 1796245039)"))
        assertEquals(null, limitedUntil("Spotify: Too many requests"))
        assertEquals(null, limitedUntil("Spotify: Not found"))
    }
}
