package io.github.batatinha.spotifast.ui

import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Info
import io.github.batatinha.spotifast.isLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Snooze
import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.R
import io.github.batatinha.spotifast.Song

/** The open.spotify.com link of a Spotify URI, or null for one without a page. */
fun spotifyLink(uri: String): String? {
    val parts = uri.split(":")
    if (parts.size != 3 || parts[0] != "spotify") return null
    return "https://open.spotify.com/${parts[1]}/${parts[2]}"
}

/** Offers the link of [uri] to the apps that can send it. */
fun share(context: Context, uri: String, title: String) {
    val link = spotifyLink(uri) ?: return
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, link)
        .putExtra(Intent.EXTRA_SUBJECT, title)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** What any song's menu offers beyond the queue and playlists. */
@Composable
fun SongMenuItems(vm: AppViewModel, song: Song, close: () -> Unit) {
    val context = LocalContext.current
    val spotifySong = song.uri.startsWith("spotify:track:")
    if (spotifySong) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.start_radio)) },
            leadingIcon = { Icon(Icons.Default.Radio, null) },
            onClick = { close(); vm.startRadio(song.uri) },
        )
    }
    song.artistUris.firstOrNull()?.let { artist ->
        DropdownMenuItem(
            text = { Text(stringResource(R.string.go_to_artist)) },
            leadingIcon = { Icon(Icons.Default.Person, null) },
            onClick = { close(); vm.openArtist(artist, song.artists.substringBefore(",").trim()) },
        )
    }
    if (spotifyLink(song.uri) != null) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.share)) },
            leadingIcon = { Icon(Icons.Default.Share, null) },
            onClick = { close(); share(context, song.uri, song.name) },
        )
    }
    if (!song.isLocal()) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.play_next)) },
            leadingIcon = { Icon(Icons.Default.SkipNext, null) },
            onClick = { close(); vm.playNext(song) },
        )
    }
    if (spotifySong) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.credits)) },
            leadingIcon = { Icon(Icons.Default.Info, null) },
            onClick = { close(); vm.showCredits(song.uri, song.name) },
        )
    }
    var rating by remember { mutableStateOf(false) }
    var snoozing by remember { mutableStateOf(false) }
    if (rating) RateDialog(vm, song.uri, song.name) { rating = false; close() }
    if (snoozing) SnoozeDialog(vm, song) { snoozing = false; close() }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.rate_and_tag)) },
        leadingIcon = { Icon(Icons.Default.Star, null) },
        onClick = { rating = true },
    )
    if (spotifySong) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.in_which_playlists)) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            onClick = { close(); vm.findPlaylistsWith(song) },
        )
    }
    DropdownMenuItem(
        text = { Text(stringResource(R.string.tired_of_song)) },
        leadingIcon = { Icon(Icons.Default.Snooze, null) },
        onClick = { snoozing = true },
    )
    val songBlocked = song.uri in vm.blocklist.songs
    DropdownMenuItem(
        text = { Text(stringResource(if (songBlocked) R.string.unblock_song else R.string.block_song)) },
        leadingIcon = { Icon(Icons.Default.Block, null) },
        onClick = { close(); vm.blockSong(song, !songBlocked) },
    )
    val artistUri = song.artistUris.firstOrNull()
    if (artistUri != null) {
        val name = song.artists.substringBefore(",").trim()
        val artistBlocked = artistUri in vm.blocklist.artists
        DropdownMenuItem(
            text = { Text(stringResource(if (artistBlocked) R.string.unblock_artist else R.string.block_artist, name)) },
            leadingIcon = { Icon(Icons.Default.Block, null) },
            onClick = { close(); vm.blockArtist(artistUri, name, !artistBlocked) },
        )
    }
    ExtensionSongItems(vm, song, close)
}
