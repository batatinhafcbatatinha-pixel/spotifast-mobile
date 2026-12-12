package io.github.batatinha.spotifast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.Collection
import io.github.batatinha.spotifast.R
import java.util.Calendar

/**
 * The first page: what was played lately, Spotify's mixes the account
 * saved, and its favourite artists lately, each a row of covers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel) {
    val greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> R.string.good_morning
        in 12..17 -> R.string.good_afternoon
        else -> R.string.good_evening
    }
    Column {
        TopAppBar(title = { Text(stringResource(greeting), fontWeight = FontWeight.Bold) })
        LazyColumn(Modifier.fillMaxSize()) {
            if (!vm.status.playbackSignedIn && !vm.spotifyAppMode) item { PlaybackSetupNote() }
            shelf(R.string.recently_played, vm.recentCollections, vm)
            shelf(R.string.made_for_you, vm.madeForYou, vm)
            shelf(R.string.your_top_artists, vm.homeArtists.map(vm::look), vm)
            shelf(R.string.your_playlists, vm.playlists.filter { it.ownedBy(vm.me) }.take(20), vm)
            shelf(R.string.listen_later, vm.listenLater, vm)
            if (vm.albums.isNotEmpty() || vm.listenLater.isNotEmpty()) {
                item {
                    androidx.compose.material3.OutlinedButton(onClick = vm::randomAlbum, modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.random_album))
                    }
                }
            }
            if (!vm.hideTalk) shelf(R.string.podcasts, vm.shows.take(20), vm)
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.shelf(title: Int, items: List<Collection>, vm: AppViewModel) {
    if (items.isEmpty()) return
    item { SectionTitle(stringResource(title)) }
    item {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.uri }) { collection -> Card(collection) { vm.open(collection) } }
        }
    }
}

@Composable
private fun Card(collection: Collection, onClick: () -> Unit) {
    val round = collection.kind == Collection.Kind.Artist
    Column(
        Modifier.width(140.dp).clickable(onClick = onClick),
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Cover(collection.imageUrl, 140.dp, round = round, art = collection.coverArt())
        Text(
            collection.name,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = if (round) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun PlaybackSetupNote() {
    Text(
        stringResource(R.string.playback_setup_text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}
