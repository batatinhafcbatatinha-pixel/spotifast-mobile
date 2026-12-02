package io.github.batatinha.spotifast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.Collection
import io.github.batatinha.spotifast.R
import io.github.batatinha.spotifast.Rating
import io.github.batatinha.spotifast.SmartOrder
import io.github.batatinha.spotifast.SmartRules
import io.github.batatinha.spotifast.Song
import io.github.batatinha.spotifast.parseTags

/** Stars, 1 to 5; tapping the one given takes it back. */
@Composable
fun Stars(stars: Int, onPick: (Int) -> Unit) {
    Row {
        (1..5).forEach { n ->
            IconButton(onClick = { onPick(if (n == stars) 0 else n) }) {
                Icon(
                    if (n <= stars) Icons.Default.Star else Icons.Default.StarBorder,
                    stringResource(R.string.stars, n),
                    tint = if (n <= stars) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The listener's own stars and tags for a song or an album, kept on the phone. */
@Composable
fun RateDialog(vm: AppViewModel, uri: String, title: String, onDismiss: () -> Unit) {
    val current = vm.ratings[uri] ?: Rating()
    var stars by remember { mutableStateOf(current.stars) }
    var tags by rememberSaveable { mutableStateOf(current.tags.joinToString(", ")) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Stars(stars) { stars = it }
                OutlinedTextField(
                    tags,
                    { tags = it },
                    label = { Text(stringResource(R.string.tags)) },
                    placeholder = { Text(stringResource(R.string.tags_hint)) },
                    singleLine = true,
                )
                val known = vm.allTags.filterNot { known -> parseTags(tags).any { it.equals(known, ignoreCase = true) } }
                if (known.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        known.take(4).forEach { tag ->
                            FilterChip(selected = false, onClick = { tags = (parseTags(tags) + tag).joinToString(", ") }, label = { Text(tag) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.rate(uri, Rating(stars, parseTags(tags))); onDismiss() }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Sets a song aside for a while instead of blocking it for good. */
@Composable
fun SnoozeDialog(vm: AppViewModel, song: Song, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tired_of_song)) },
        text = {
            Column {
                Text(stringResource(R.string.tired_of_song_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                listOf(7, 30, 90).forEach { days ->
                    Text(
                        pluralStringResource(R.plurals.for_days, days, days),
                        modifier = Modifier.fillMaxWidth().clickable { vm.snooze(song, days); onDismiss() }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The account's playlists holding a song. */
@Composable
fun ContainingDialog(vm: AppViewModel) {
    val (song, lists) = vm.containing ?: return
    val close = { vm.containing = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.in_which_playlists)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(song.name, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                when {
                    lists == null -> CircularProgressIndicator()
                    lists.isEmpty() -> Text(stringResource(R.string.in_no_playlist))
                    else -> lists.forEach { playlist ->
                        Text(
                            playlist.name,
                            modifier = Modifier.fillMaxWidth().clickable { close(); vm.open(playlist) }.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (!lists.isNullOrEmpty() && lists.any { it.editableBy(vm.me) }) {
                TextButton(onClick = { close(); vm.removeEverywhere(song, lists) }) { Text(stringResource(R.string.remove_from_all)) }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } },
    )
}

/** The rules of a smart playlist, new or to change. */
@Composable
fun SmartRulesDialog(vm: AppViewModel, old: SmartRules?, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var artist by rememberSaveable { mutableStateOf(old?.artist ?: "") }
    var fromYear by rememberSaveable { mutableStateOf(old?.fromYear?.toString() ?: "") }
    var toYear by rememberSaveable { mutableStateOf(old?.toYear?.toString() ?: "") }
    var neverHeard by rememberSaveable { mutableStateOf(old?.neverHeard ?: false) }
    var minPlays by rememberSaveable { mutableStateOf(old?.minPlays?.takeIf { it > 0 }?.toString() ?: "") }
    var minStars by remember { mutableStateOf(old?.minStars ?: 0) }
    var tag by rememberSaveable { mutableStateOf(old?.tag ?: "") }
    var order by remember { mutableStateOf(old?.order ?: SmartOrder.Newest) }
    var limit by rememberSaveable { mutableStateOf((old?.limit ?: 100).toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (old == null) R.string.new_smart_playlist else R.string.edit_smart_playlist)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.smart_from_liked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(name, { name = it.take(100) }, label = { Text(stringResource(R.string.playlist_name)) }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text(stringResource(R.string.artist)) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(fromYear, { fromYear = it.filter(Char::isDigit).take(4) }, label = { Text(stringResource(R.string.from_year)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(toYear, { toYear = it.filter(Char::isDigit).take(4) }, label = { Text(stringResource(R.string.to_year)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.never_heard), Modifier.weight(1f))
                    Switch(neverHeard, { neverHeard = it })
                }
                OutlinedTextField(minPlays, { minPlays = it.filter(Char::isDigit).take(4) }, label = { Text(stringResource(R.string.min_plays)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text(stringResource(R.string.min_stars))
                Stars(minStars) { minStars = it }
                OutlinedTextField(tag, { tag = it }, label = { Text(stringResource(R.string.tag)) }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmartOrder.entries.forEach { option ->
                        FilterChip(selected = order == option, onClick = { order = option }, label = { Text(stringResource(option.label)) })
                    }
                }
                OutlinedTextField(limit, { limit = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.max_songs)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = {
                    vm.saveSmart(
                        SmartRules(
                            name = name.trim(),
                            artist = artist.trim(),
                            fromYear = fromYear.toIntOrNull(),
                            toYear = toYear.toIntOrNull(),
                            neverHeard = neverHeard,
                            minPlays = minPlays.toIntOrNull() ?: 0,
                            minStars = minStars,
                            tag = tag.trim(),
                            order = order,
                            limit = (limit.toIntOrNull() ?: 100).coerceIn(1, 10_000),
                        ),
                        old,
                    )
                    onDismiss()
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The smart playlists: each opens its Spotify playlist; refresh, change or delete them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartScreen(vm: AppViewModel) {
    var editing by remember { mutableStateOf<SmartRules?>(null) }
    var creating by remember { mutableStateOf(false) }
    if (creating) SmartRulesDialog(vm, null) { creating = false }
    editing?.let { rules -> SmartRulesDialog(vm, rules) { editing = null } }
    Column {
        TopAppBar(
            title = { Text(stringResource(R.string.smart_playlists)) },
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                IconButton(onClick = { vm.refreshSmartPlaylists() }) { Icon(Icons.Default.Refresh, stringResource(R.string.refresh)) }
                IconButton(onClick = { creating = true }) { Icon(Icons.Default.Add, stringResource(R.string.new_smart_playlist)) }
            },
        )
        Text(
            stringResource(R.string.smart_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            if (vm.smartRules.isEmpty()) item { EmptyNote(stringResource(R.string.no_smart_playlists)) }
            itemsIndexed(vm.smartRules, key = { i, _ -> "s$i" }) { _, rules ->
                val playlist = vm.playlists.firstOrNull { it.id == rules.playlistId }
                Row(
                    Modifier.fillMaxWidth().clickable { if (playlist != null) vm.open(playlist) else editing = rules }.padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        Text(rules.name)
                        Text(
                            playlist?.let { pluralStringResource(R.plurals.song_count, it.total, it.total) } ?: stringResource(R.string.not_written_yet),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { editing = rules }) { Text(stringResource(R.string.edit)) }
                    IconButton(onClick = { vm.deleteSmart(rules) }) { Icon(Icons.Default.Delete, stringResource(R.string.remove)) }
                }
            }
        }
    }
}

/** The newest albums and singles of the artists the account follows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReleasesFeedScreen(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadReleasesFeed() }
    val releases = vm.releasesFeedItems
    Column {
        TopAppBar(
            title = { Text(stringResource(R.string.new_releases)) },
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
        )
        LazyColumn(Modifier.fillMaxSize()) {
            if (releases == null) item { Row(Modifier.fillMaxWidth().padding(32.dp)) { CircularProgressIndicator() } }
            if (releases != null && releases.isEmpty()) item { EmptyNote(stringResource(R.string.no_releases)) }
            itemsIndexed(releases.orEmpty(), key = { i, _ -> "r$i" }) { _, release ->
                CollectionRow(release.copy(subtitle = listOfNotNull(release.releaseDate, release.subtitle).joinToString(" · "))) { vm.open(release) }
            }
        }
    }
}

/** What a song row adds under its artists: its plays here and its stars. */
@Composable
fun songDetail(vm: AppViewModel, song: Song): String? {
    val plays = vm.playCounts[song.uri] ?: 0
    val stars = vm.ratings[song.uri]?.stars ?: 0
    return listOfNotNull(
        plays.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.play_count, it, it) },
        stars.takeIf { it > 0 }?.let { "★".repeat(it) },
    ).joinToString(" · ").ifEmpty { null }
}

/** For a collection's menu: whether it can be liked whole. */
fun Collection.canLikeAll(): Boolean = kind == Collection.Kind.Album || kind == Collection.Kind.Playlist
