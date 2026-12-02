package io.github.batatinha.spotifast.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.Collection
import io.github.batatinha.spotifast.R
import io.github.batatinha.spotifast.ReleaseGroup

private val ReleaseGroup.label: Int
    get() = when (this) {
        ReleaseGroup.Albums -> R.string.albums
        ReleaseGroup.Singles -> R.string.singles_and_eps
        ReleaseGroup.Features -> R.string.features
    }

/** How many popular songs show before "Show all". */
private const val POPULAR_SHOWN = 5

/**
 * An artist: their popular songs, then their albums, their singles and EPs,
 * and the releases they appear on, one group at a time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistScreen(vm: AppViewModel, artist: Collection) {
    val top = vm.songs[artist.uri]
    val playing by remember { derivedStateOf { vm.player.track?.uri } }
    var group by rememberSaveable(artist.uri) { mutableStateOf(ReleaseGroup.Albums) }
    var allPopular by rememberSaveable(artist.uri) { mutableStateOf(false) }
    LaunchedEffect(artist.uri, group) { vm.loadReleases(artist, group) }
    val releases = vm.releases[artist.uri to group]
    val following = vm.following[artist.uri]
    Column {
        TopAppBar(
            title = { Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            },
        )
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(artist.imageUrl, 180.dp, round = true)
                    Spacer(Modifier.height(12.dp))
                    Text(artist.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (following != null) {
                            OutlinedButton(onClick = { vm.follow(artist, !following) }) {
                                Text(stringResource(if (following) R.string.following_artist else R.string.follow))
                            }
                        }
                        Button(onClick = { vm.playShown(artist, top.orEmpty(), null) }, enabled = !top.isNullOrEmpty()) {
                            Icon(Icons.Default.PlayArrow, null)
                        }
                        OutlinedButton(onClick = { vm.playShown(artist, top.orEmpty(), null, shuffle = true) }, enabled = !top.isNullOrEmpty()) {
                            Icon(Icons.Default.Shuffle, null)
                        }
                    }
                }
            }
            item { SectionTitle(stringResource(R.string.popular)) }
            if (top == null) {
                item { Loading() }
            } else {
                val shown = if (allPopular) top else top.take(POPULAR_SHOWN)
                itemsIndexed(shown, key = { i, _ -> "p$i" }) { index, song ->
                    SongRow(
                        song,
                        current = song.uri == playing,
                        onClick = { vm.playShown(artist, top, index) },
                        onQueue = { vm.queue(song) },
                        onAddToPlaylist = { vm.adding = listOf(song.uri) },
                    )
                }
                if (top.size > POPULAR_SHOWN) {
                    item {
                        TextButton(onClick = { allPopular = !allPopular }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(if (allPopular) R.string.show_less else R.string.show_all_popular))
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReleaseGroup.entries.forEach { option ->
                        FilterChip(selected = option == group, onClick = { group = option }, label = { Text(stringResource(option.label)) })
                    }
                }
            }
            when {
                releases == null && (artist.uri to group) in vm.releasesLoading -> item { Loading() }
                releases.isNullOrEmpty() -> item { EmptyNote(stringResource(R.string.nothing_here)) }
                else -> itemsIndexed(releases, key = { i, _ -> "r$i" }) { _, release ->
                    val year = release.releaseDate?.take(4)
                    val detail = when (group) {
                        ReleaseGroup.Features -> listOfNotNull(year, release.subtitle.ifEmpty { null })
                        else -> listOfNotNull(year, pluralStringResource(R.plurals.song_count, release.total, release.total).takeIf { release.total > 0 })
                    }.joinToString(" · ")
                    CollectionRow(release.copy(subtitle = detail)) { vm.open(release) }
                }
            }
        }
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/**
 * The account's profile: its picture and name, the public playlists it
 * made, which are what others see, and the artists it follows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(vm: AppViewModel) {
    val profile = vm.profile
    val playlists = vm.profilePlaylists
    Column {
        TopAppBar(
            title = { Text(stringResource(R.string.your_profile)) },
            navigationIcon = {
                IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            },
        )
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(profile?.imageUrl, 140.dp, round = true)
                    Spacer(Modifier.height(12.dp))
                    Text(profile?.name ?: "", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val counts = listOfNotNull(
                        pluralStringResource(R.plurals.public_playlists, playlists.size, playlists.size),
                        profile?.followers?.let { pluralStringResource(R.plurals.followers, it, it) },
                        profile?.let { stringResource(R.string.following_count, it.following.size) },
                    )
                    Text(counts.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.profile_edit_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            item { SectionTitle(stringResource(R.string.playlists)) }
            if (playlists.isEmpty()) item { EmptyNote(stringResource(R.string.no_public_playlists)) }
            itemsIndexed(playlists, key = { i, _ -> "p$i" }) { _, playlist -> CollectionRow(playlist) { vm.open(playlist) } }
            if (profile == null) {
                item { Loading() }
            } else if (profile.following.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.followed_artists)) }
                itemsIndexed(profile.following, key = { i, _ -> "a$i" }) { _, artist -> CollectionRow(artist) { vm.open(artist) } }
            }
        }
    }
}
