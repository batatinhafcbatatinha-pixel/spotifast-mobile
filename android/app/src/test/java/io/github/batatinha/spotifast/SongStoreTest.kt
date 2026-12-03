package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class SongStoreTest {
    private val song = Song(
        uri = "spotify:track:1", name = "Karma Police", artists = "Radiohead", album = "OK Computer",
        imageUrl = "https://i.scdn.co/image/x", durationMs = 264_000, playable = true, order = 3,
        addedAt = "2024-01-02T03:04:05Z", releaseDate = "1997-05-21", explicit = true, popularity = 80,
        artistUris = listOf("spotify:artist:r"),
    )

    @Test
    fun keepsEverySongFieldThroughShortJson() {
        val back = songsFromJson(org.json.JSONArray(songsToJson(listOf(song, song.copy(playable = false, popularity = -1, artistUris = emptyList()))).toString()))
        assertEquals(listOf(song, song.copy(playable = false, popularity = -1, artistUris = emptyList())), back)
    }

    @Test
    fun keepsByVersionAndForgetsOnDrop() {
        SongStore.dir = Files.createTempDirectory("songs").toFile()
        SongStore.put("abc", "v1", listOf(song))
        val kept = SongStore.get("abc")!!
        assertEquals("v1", kept.version)
        assertEquals(listOf(song), kept.songs)
        SongStore.drop("abc")
        assertNull(SongStore.get("abc"))
        SongStore.clear()
    }
}
