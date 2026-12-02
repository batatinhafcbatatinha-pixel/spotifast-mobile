package io.github.batatinha.spotifast

import org.json.JSONArray
import org.json.JSONObject

/**
 * A folder made on this phone to group playlists, with its own name and
 * picture. Spotify's own folders cannot be edited by apps, so these live
 * only here; a playlist sits in at most one.
 */
data class Folder(val id: String, val name: String, val imageUrl: String? = null, val playlists: List<String> = emptyList()) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("image", imageUrl).put("playlists", JSONArray(playlists))

    /** The folder as a library row. */
    fun asCollection(): Collection = Collection(
        id = id, uri = "spotifast:folder:$id", name = name, subtitle = "", imageUrl = imageUrl,
        kind = Collection.Kind.Folder, total = playlists.size,
    )

    companion object {
        fun fromJson(o: JSONObject) = Folder(o.getString("id"), o.optString("name"), o.optStringOrNull("image"), o.optJSONArray("playlists").strings())

        fun listFrom(text: String?): List<Folder> =
            runCatching { JSONArray(text ?: "[]").objects().map(::fromJson) }.getOrDefault(emptyList())

        fun store(list: List<Folder>): String = JSONArray(list.map { it.toJson() }).toString()
    }
}

/** [folders] with [playlists] moved into the folder [id], out of any other. */
fun moveIntoFolder(folders: List<Folder>, id: String, playlists: List<String>): List<Folder> =
    folders.map { folder ->
        if (folder.id == id) folder.copy(playlists = (folder.playlists + playlists).distinct())
        else folder.copy(playlists = folder.playlists - playlists.toSet())
    }

/**
 * [list] with [uri] put right after [current], to play next: Spotifast
 * reloads the list it handed the player with this change.
 */
fun insertNext(list: List<String>, current: Int, uri: String): List<String> =
    list.toMutableList().apply { add((current + 1).coerceIn(0, size), uri) }

/** Words that mark another take of a song or album: live, remastered, deluxe, and the like. */
private val versionWords = Regex(
    "\\b(live|ao vivo|en vivo|remaster(ed)?|remasterizad[oa]|deluxe|edition|edição|version|versão|acoustic|ac[uú]stico|demo|karaoke|instrumental)\\b",
    RegexOption.IGNORE_CASE,
)

fun isOtherVersion(name: String): Boolean = versionWords.containsMatchIn(name)

/** The search text with Spotify's own filters for years and a genre. */
fun searchQuery(text: String, years: String, genre: String): String = buildString {
    append(text.trim())
    val y = years.trim().replace(" ", "")
    if (Regex("\\d{4}(-\\d{4})?").matches(y)) append(" year:").append(y)
    if (genre.isNotBlank()) append(" genre:\"").append(genre.trim().replace("\"", "")).append('"')
}

/** The decade a release date falls in, like 1990, or null. */
fun decadeOf(releaseDate: String?): Int? = releaseDate?.take(4)?.toIntOrNull()?.let { it / 10 * 10 }

/**
 * A playing order that keeps songs of one genre together: the genres in a
 * random order, each with its songs in Spotifast's own shuffle. A song's
 * genre is its first artist's first one; songs without one go last.
 */
fun genreShuffle(
    songs: List<Song>,
    genres: Map<String, List<String>>,
    lastPlayed: Map<String, Long>,
    random: kotlin.random.Random = kotlin.random.Random.Default,
): List<Song> {
    val byGenre = songs.groupBy { song -> song.artistUris.firstNotNullOfOrNull { genres[it]?.firstOrNull() } }
    val keys: List<String?> = byGenre.keys.filterNotNull().shuffled(random) + listOf(null).filter { it in byGenre }
    return keys.flatMap { smartShuffle(byGenre.getValue(it), lastPlayed, random) }
}

/** A long time in days, hours and minutes, the largest two that are not zero. */
fun longDuration(ms: Long, day: String, hour: String, minute: String): String {
    val minutes = ms / 60_000
    val d = minutes / (24 * 60)
    val h = minutes / 60 % 24
    val m = minutes % 60
    val parts = listOfNotNull(
        d.takeIf { it > 0 }?.let { "$it $day" },
        h.takeIf { it > 0 }?.let { "$it $hour" },
        m.takeIf { it > 0 || (d == 0L && h == 0L) }?.let { "$it $minute" },
    )
    return parts.take(2).joinToString(" ")
}

/** Whether a URI is a podcast episode, a show, or an audiobook. */
fun isTalk(uri: String): Boolean =
    uri.startsWith("spotify:episode:") || uri.startsWith("spotify:show:") ||
        uri.startsWith("spotify:audiobook:") || uri.startsWith("spotify:chapter:")

/** One role of a song's credits and who filled it. */
data class CreditRole(val role: String, val names: List<String>)

/** The roles in the credits answer Spotify's clients read. */
fun parseCredits(json: String): List<CreditRole> {
    val o = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
    return o.optJSONArray("roleCredits").objects().mapNotNull { role ->
        val names = role.optJSONArray("artists").objects().map { it.optString("name") }.filter { it.isNotBlank() }
        if (names.isEmpty()) null else CreditRole(role.optString("roleTitle"), names)
    }
}

/** A watched artist's or playlist's state the last time it was checked. */
data class Watched(val name: String, val seen: List<String>) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("seen", JSONArray(seen))

    companion object {
        fun mapFrom(text: String?): Map<String, Watched> {
            val o = runCatching { JSONObject(text ?: "{}") }.getOrNull() ?: return emptyMap()
            return o.keys().asSequence().associateWith { key ->
                val w = o.getJSONObject(key)
                Watched(w.optString("name"), w.optJSONArray("seen").strings())
            }
        }

        fun store(map: Map<String, Watched>): String = JSONObject(map.mapValues { it.value.toJson() }).toString()
    }
}
