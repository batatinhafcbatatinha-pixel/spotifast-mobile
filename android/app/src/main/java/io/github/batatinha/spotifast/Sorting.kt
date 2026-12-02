package io.github.batatinha.spotifast

import androidx.annotation.StringRes

/**
 * Sorting and filtering the library and song lists. All of it happens on
 * the phone over what Spotify already sent: the Web API takes no sort
 * parameters for playlists, saved albums or playlist items.
 */

enum class LibrarySort(@StringRes val label: Int) {
    /** Spotify's library order: what you added, followed or made last first. */
    Recent(R.string.sort_library_recent),
    Played(R.string.sort_library_played),
    Name(R.string.sort_name),
    NameDesc(R.string.sort_name_desc),
    Creator(R.string.sort_creator),
    MostSongs(R.string.sort_most_songs),
    FewestSongs(R.string.sort_fewest_songs),
}

enum class LibraryShow(@StringRes val label: Int) {
    All(R.string.show_all),
    Playlists(R.string.playlists),
    Albums(R.string.albums),
    Podcasts(R.string.podcasts),
    Mine(R.string.show_mine),
    BySpotify(R.string.show_spotify),
}

enum class SongSort(@StringRes val label: Int) {
    Default(R.string.sort_default),
    AddedNew(R.string.sort_added_new),
    AddedOld(R.string.sort_added_old),
    Title(R.string.sort_title),
    Artist(R.string.sort_artist),
    Album(R.string.sort_album),
    Shortest(R.string.sort_shortest),
    Longest(R.string.sort_longest),
    Newest(R.string.sort_newest),
    Oldest(R.string.sort_oldest),
    Popular(R.string.sort_popular),
    MostPlayed(R.string.sort_most_played),
}

enum class LengthFilter(@StringRes val label: Int, val range: LongRange) {
    Any(R.string.length_any, 0L..kotlin.Long.MAX_VALUE),
    Brief(R.string.length_brief, 0L until 180_000L),
    Medium(R.string.length_medium, 180_000L..300_000L),
    Lengthy(R.string.length_lengthy, 300_001L..kotlin.Long.MAX_VALUE),
}

data class SongFilter(
    val text: String = "",
    val length: LengthFilter = LengthFilter.Any,
    val hideExplicit: Boolean = false,
    /** Only songs this account has no play of in the play log. */
    val neverHeard: Boolean = false,
    /** Only songs the listener gave at least this many stars. */
    val minStars: Int = 0,
    /** Only songs the listener tagged so; blank for any. */
    val tag: String = "",
) {
    val active: Boolean get() = text.isNotBlank() || length != LengthFilter.Any || hideExplicit || neverHeard || minStars > 0 || tag.isNotBlank()
}

private fun key(text: String) = text.trim().lowercase()

private fun Collection.matches(text: String): Boolean =
    text.isBlank() || key(name).contains(key(text)) || key(subtitle).contains(key(text))

fun arrangeLibrary(
    items: List<Collection>,
    sort: LibrarySort,
    show: LibraryShow,
    text: String,
    myId: String?,
    played: Map<String, String>,
): List<Collection> {
    val shown = items.filter {
        when (show) {
            LibraryShow.All -> true
            LibraryShow.Playlists -> it.kind == Collection.Kind.Playlist
            LibraryShow.Albums -> it.kind == Collection.Kind.Album
            LibraryShow.Podcasts -> it.kind == Collection.Kind.Show
            LibraryShow.Mine -> it.ownedBy(myId)
            LibraryShow.BySpotify -> it.kind == Collection.Kind.Playlist && it.ownerId == "spotify"
        } && it.matches(text)
    }
    return when (sort) {
        // Playlists first in library order, then albums by when they were saved.
        LibrarySort.Recent -> shown.sortedWith(
            compareBy<Collection> { it.kind != Collection.Kind.Playlist }
                .thenByDescending { it.addedAt ?: "" }
                .thenBy { it.order },
        )
        // Played ones by last play; the rest keep the library order after them.
        LibrarySort.Played -> shown.sortedWith(
            compareByDescending<Collection> { played[it.uri] ?: "" }
                .thenBy { it.kind != Collection.Kind.Playlist }
                .thenBy { it.order },
        )
        LibrarySort.Name -> shown.sortedBy { key(it.name) }
        LibrarySort.NameDesc -> shown.sortedByDescending { key(it.name) }
        LibrarySort.Creator -> shown.sortedWith(compareBy({ key(it.subtitle) }, { key(it.name) }))
        LibrarySort.MostSongs -> shown.sortedByDescending { it.total }
        LibrarySort.FewestSongs -> shown.sortedBy { it.total }
    }
}

fun arrangeSongs(
    songs: List<Song>,
    sort: SongSort,
    filter: SongFilter,
    heard: Set<String> = emptySet(),
    plays: Map<String, Int> = emptyMap(),
    ratings: Map<String, Rating> = emptyMap(),
): List<Song> {
    val shown = songs.filter { song ->
        (filter.text.isBlank() ||
            key(song.name).contains(key(filter.text)) ||
            key(song.artists).contains(key(filter.text)) ||
            key(song.album).contains(key(filter.text))) &&
            song.durationMs in filter.length.range &&
            !(filter.hideExplicit && song.explicit) &&
            !(filter.neverHeard && song.uri in heard) &&
            (ratings[song.uri]?.stars ?: 0) >= filter.minStars &&
            (filter.tag.isBlank() || ratings[song.uri]?.tags?.any { it.equals(filter.tag, ignoreCase = true) } == true)
    }
    return when (sort) {
        SongSort.Default -> shown.sortedBy { it.order }
        SongSort.AddedNew -> shown.sortedByDescending { it.addedAt ?: "" }
        SongSort.AddedOld -> shown.sortedBy { it.addedAt ?: "￿" }
        SongSort.Title -> shown.sortedBy { key(it.name) }
        SongSort.Artist -> shown.sortedWith(compareBy({ key(it.artists) }, { key(it.album) }, { it.order }))
        SongSort.Album -> shown.sortedWith(compareBy({ key(it.album) }, { it.order }))
        SongSort.Shortest -> shown.sortedBy { it.durationMs }
        SongSort.Longest -> shown.sortedByDescending { it.durationMs }
        SongSort.Newest -> shown.sortedByDescending { it.releaseDate ?: "" }
        SongSort.Oldest -> shown.sortedBy { it.releaseDate ?: "￿" }
        SongSort.Popular -> shown.sortedByDescending { it.popularity }
        SongSort.MostPlayed -> shown.sortedWith(compareByDescending<Song> { plays[it.uri] ?: 0 }.thenBy { it.order })
    }
}

/** Sorts that only make sense when Spotify sent the data behind them. */
fun songSorts(songs: List<Song>): List<SongSort> = SongSort.entries.filter { sort ->
    when (sort) {
        SongSort.AddedNew, SongSort.AddedOld -> songs.any { it.addedAt != null }
        SongSort.Newest, SongSort.Oldest -> songs.any { it.releaseDate != null }
        SongSort.Popular -> songs.any { it.popularity > 0 }
        else -> true
    }
}
