package io.github.batatinha.spotifast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private fun playlist(uri: String, owner: String? = "me", name: String = uri, subtitle: String = "") = Collection(
        id = uri.removePrefix("spotify:playlist:"),
        uri = uri,
        name = name,
        subtitle = subtitle,
        imageUrl = null,
        kind = Collection.Kind.Playlist,
        ownerId = owner,
    )

    @Test
    fun the_rootlist_keeps_playlists_shared_by_invitation_the_web_api_leaves_out() {
        val web = listOf(playlist("spotify:playlist:a", subtitle = "Me"))
        val rootlist = listOf(
            playlist("spotify:playlist:shared", owner = "friend").copy(canEdit = true),
            playlist("spotify:playlist:a"),
        )
        val merged = mergeLibrary(rootlist, web)
        assertEquals(listOf("spotify:playlist:shared", "spotify:playlist:a"), merged.map { it.uri })
        assertEquals(listOf(0, 1), merged.map { it.order })
        // The Web API's owner name wins; without one the owner's id shows.
        assertEquals("Me", merged[1].subtitle)
        assertEquals("friend", merged[0].subtitle)
        assertTrue(merged[0].editableBy("me"))
    }

    @Test
    fun without_the_rootlist_the_web_api_list_is_the_library() {
        val web = listOf(playlist("spotify:playlist:a"))
        assertEquals(web, mergeLibrary(null, web))
        assertEquals(web, mergeLibrary(emptyList(), web))
    }

    @Test
    fun only_the_owner_renames_but_collaborators_add_songs() {
        val mine = playlist("spotify:playlist:a")
        val theirs = playlist("spotify:playlist:b", owner = "friend")
        assertTrue(mine.ownedBy("me"))
        assertFalse(theirs.ownedBy("me"))
        assertFalse(theirs.editableBy("me"))
        assertTrue(theirs.copy(collaborative = true).editableBy("me"))
        assertFalse(theirs.copy(collaborative = true).ownedBy("me"))
    }

    @Test
    fun spotifys_own_playlists_have_their_own_filter() {
        val items = listOf(
            playlist("spotify:playlist:a"),
            playlist("spotify:playlist:dw", owner = "spotify"),
            playlist("spotify:playlist:b", owner = "friend"),
        )
        val bySpotify = arrangeLibrary(items, LibrarySort.Name, LibraryShow.BySpotify, "", "me", emptyMap())
        assertEquals(listOf("spotify:playlist:dw"), bySpotify.map { it.uri })
        val mine = arrangeLibrary(items, LibrarySort.Name, LibraryShow.Mine, "", "me", emptyMap())
        assertEquals(listOf("spotify:playlist:a"), mine.map { it.uri })
    }

    @Test
    fun a_songs_artist_opens_by_its_uri() {
        val artist = artistFromUri("spotify:artist:abc", "Beatles")
        assertEquals("abc", artist?.id)
        assertEquals(Collection.Kind.Artist, artist?.kind)
        assertEquals(null, artistFromUri("spotify:local:x", "Someone"))
        assertEquals(null, artistFromUri("spotify:artist:", "Nobody"))
    }
}
