package io.github.batatinha.spotifast

/**
 * Spotify often has a record or a song twice, an explicit edition and a
 * clean one, and lists both. Which of the two the app shows.
 */
enum class Edition {
    /** Both editions, as Spotify lists them. */
    Both,

    /** Only the explicit edition when there are both. */
    Explicit,

    /** Only the clean edition when there are both: what skipping explicit songs wants. */
    Clean,
}

object Editions {
    /**
     * [songs] with, for each song listed in both editions (same name, same
     * artists), only the one [keep] asks for, in the place the first of
     * them had. Songs listed once are untouched.
     */
    fun songs(songs: List<Song>, keep: Edition): List<Song> {
        if (keep == Edition.Both) return songs
        val groups = songs.groupBy { it.name.trim().lowercase() to it.artists.trim().lowercase() }
        val chosen = groups.mapValues { (_, same) ->
            val wanted = same.firstOrNull { it.explicit == (keep == Edition.Explicit) }
            if (same.any { it.explicit } && same.any { !it.explicit } && wanted != null) wanted else null
        }
        val placed = mutableSetOf<Pair<String, String>>()
        return songs.mapNotNull { song ->
            val key = song.name.trim().lowercase() to song.artists.trim().lowercase()
            val pick = chosen[key] ?: return@mapNotNull song
            if (placed.add(key)) pick else null
        }
    }

    /**
     * [releases] with each record once. Spotify can list a record twice
     * under two ids: same name, same day, same number of songs. A copy for
     * another market is dropped; of an explicit and a clean edition the one
     * [keep] asks for stays, or both with [Edition.Both]. [isExplicit] is
     * asked only about records listed more than once, which are few.
     */
    suspend fun releases(releases: List<Collection>, keep: Edition, isExplicit: suspend (Collection) -> Boolean?): List<Collection> {
        val unique = releases.distinctBy { it.uri }
        val groups = unique.groupBy { Triple(it.name.trim().lowercase(), it.releaseDate, it.total) }
        val dropped = mutableSetOf<String>()
        for (same in groups.values.filter { it.size > 1 }) {
            val explicit = same.associateWith { isExplicit(it) }
            val kept: List<Collection> = when {
                // Unknown, or all the same edition: copies, of which the first is enough.
                explicit.values.any { it == null } || explicit.values.distinct().size == 1 -> listOf(same.first())
                keep == Edition.Both -> listOfNotNull(same.firstOrNull { explicit[it] == true }, same.firstOrNull { explicit[it] == false })
                else -> listOfNotNull(same.firstOrNull { explicit[it] == (keep == Edition.Explicit) })
            }
            same.filter { it !in kept }.forEach { dropped += it.uri }
        }
        return unique.filter { it.uri !in dropped }
    }
}
