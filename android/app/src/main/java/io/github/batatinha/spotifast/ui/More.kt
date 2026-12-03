package io.github.batatinha.spotifast.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.Collection
import io.github.batatinha.spotifast.R
import io.github.batatinha.spotifast.ReleaseGroup
import io.github.batatinha.spotifast.decadeOf
import io.github.batatinha.spotifast.longDuration

/** A menu entry with a tick for a choice that is on or off. */
@Composable
fun CheckItem(label: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        trailingIcon = { Checkbox(checked = on, onCheckedChange = null) },
        onClick = { onChange(!on) },
    )
}

/** A long time in the phone's language: days, hours, minutes. */
@Composable
fun durationText(ms: Long): String =
    longDuration(ms, stringResource(R.string.unit_day), stringResource(R.string.unit_hour), stringResource(R.string.unit_minute))

/** Chooses a folder for [uris], or makes a new one; with no [uris], just makes one. */
@Composable
fun FolderPickDialog(vm: AppViewModel, uris: List<String>, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (uris.isEmpty()) R.string.new_folder else R.string.move_to_folder)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (uris.isNotEmpty()) {
                    vm.folders.forEach { folder ->
                        Text(
                            folder.name,
                            modifier = Modifier.fillMaxWidth().clickable { vm.moveToFolder(folder, uris); onDismiss() }.padding(vertical = 12.dp),
                        )
                    }
                }
                OutlinedTextField(name, { name = it.take(60) }, label = { Text(stringResource(R.string.new_folder_name)) }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { vm.createFolder(name, uris); onDismiss() }) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A folder made on this phone: its playlists, which can be shuffled together. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolderScreen(vm: AppViewModel, opened: Collection) {
    val folder = vm.folderOf(opened) ?: run {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    val lists = folder.playlists.mapNotNull { uri -> vm.playlists.firstOrNull { it.uri == uri } }
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setFolderCover(folder, uri)
    }
    if (renaming) {
        var name by rememberSaveable { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.rename_folder)) },
            text = { OutlinedTextField(name, { name = it.take(60) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { vm.renameFolder(folder, name); renaming = false }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Column {
        TopAppBar(
            title = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            actions = {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.rename_folder)) }, onClick = { menu = false; renaming = true })
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.change_cover)) },
                            onClick = { menu = false; pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        )
                        DropdownMenuItem(text = { Text(stringResource(R.string.delete_folder)) }, onClick = { menu = false; vm.deleteFolder(folder) })
                    }
                }
            },
        )
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(folder.imageUrl, 160.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(folder.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.folder_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.shuffleTogether(lists) }, enabled = lists.isNotEmpty()) {
                        Icon(Icons.Default.Shuffle, null)
                        Text(" " + stringResource(R.string.shuffle_together))
                    }
                }
            }
            if (lists.isEmpty()) item { EmptyNote(stringResource(R.string.folder_empty)) }
            itemsIndexed(lists, key = { _, it -> it.uri }) { _, playlist ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { CollectionRow(playlist) { vm.open(playlist) } }
                    IconButton(onClick = { vm.removeFromFolder(folder, playlist.uri) }) {
                        Icon(Icons.Default.Close, stringResource(R.string.remove_from_folder))
                    }
                }
            }
        }
    }
}

/**
 * A chip that opens a list to choose one option from; [selected] is the
 * option chosen now, and [active] marks the chip as narrowing the list.
 */
@Composable
fun SelectChip(
    label: String,
    active: Boolean,
    options: List<String>,
    selected: Int,
    footer: (@Composable () -> Unit)? = null,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = active,
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    trailingIcon = if (i == selected) ({ Icon(Icons.Default.Check, null) }) else null,
                    onClick = { open = false; onSelect(i) },
                )
            }
            if (footer != null) {
                HorizontalDivider()
                footer()
            }
        }
    }
}

/** A decade and a genre to narrow the saved albums, each a select. */
@Composable
fun AlbumFilters(vm: AppViewModel) {
    LaunchedEffect(vm.albums.size) { vm.loadAlbumGenres() }
    val decades = vm.albums.mapNotNull { decadeOf(it.releaseDate) }.distinct().sortedDescending()
    val genres = vm.albums.mapNotNull(vm::genreOf).groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(30)
    val anyDecade = stringResource(R.string.any_decade)
    val decadeNames = decades.map { stringResource(R.string.decade, it) }
    SelectChip(
        label = vm.albumDecade?.let { stringResource(R.string.decade, it) } ?: anyDecade,
        active = vm.albumDecade != null,
        options = listOf(anyDecade) + decadeNames,
        selected = vm.albumDecade?.let { decades.indexOf(it) + 1 } ?: 0,
    ) { vm.albumDecade = if (it == 0) null else decades[it - 1] }
    if (genres.isNotEmpty() || vm.albumGenre != null) {
        val anyGenre = stringResource(R.string.any_genre)
        SelectChip(
            label = vm.albumGenre ?: anyGenre,
            active = vm.albumGenre != null,
            options = listOf(anyGenre) + genres,
            selected = vm.albumGenre?.let { genres.indexOf(it) + 1 } ?: 0,
        ) { vm.albumGenre = if (it == 0) null else genres[it - 1] }
    }
}

/** Years, a genre, and leaving out live, remastered and deluxe takes. */
@Composable
fun SearchOptions(vm: AppViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    val active = vm.searchYears.isNotBlank() || vm.searchGenre.isNotBlank() || vm.searchHideVersions
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(
            selected = active,
            onClick = { open = !open },
            label = { Text(stringResource(R.string.search_filters)) },
            leadingIcon = { Icon(Icons.Default.Tune, null) },
        )
    }
    if (!open) return
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                vm.searchYears,
                { vm.searchYears = it.filter { c -> c.isDigit() || c == '-' }.take(9); vm.search(vm.query) },
                label = { Text(stringResource(R.string.search_years)) },
                placeholder = { Text("1990-1999") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                vm.searchGenre,
                { vm.searchGenre = it.take(40); vm.search(vm.query) },
                label = { Text(stringResource(R.string.search_genre)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.hide_versions), Modifier.weight(1f))
            Switch(vm.searchHideVersions, { vm.searchHideVersions = it })
        }
    }
}

/** A song's credits: who performed, wrote and produced it. */
@Composable
fun CreditsDialog(vm: AppViewModel) {
    val (title, roles) = vm.credits ?: return
    val close = { vm.credits = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.credits)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
                when {
                    roles == null -> CircularProgressIndicator()
                    roles.isEmpty() -> Text(stringResource(R.string.no_credits))
                    else -> roles.forEach { role ->
                        Text(role.role, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        Text(role.names.joinToString(", "))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.close)) } },
    )
}

/** Every song of an artist, from the release groups chosen, to add to playlists. */
@Composable
fun DiscographyDialog(vm: AppViewModel, artist: Collection, onDismiss: () -> Unit) {
    var groups by remember { mutableStateOf(setOf(ReleaseGroup.Albums, ReleaseGroup.Singles)) }
    val labels = mapOf(ReleaseGroup.Albums to R.string.albums, ReleaseGroup.Singles to R.string.singles_and_eps, ReleaseGroup.Features to R.string.features)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_discography)) },
        text = {
            Column {
                ReleaseGroup.entries.forEach { group ->
                    Row(
                        Modifier.fillMaxWidth().clickable { groups = if (group in groups) groups - group else groups + group },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(group in groups, null)
                        Text(stringResource(labels.getValue(group)))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = groups.isNotEmpty(), onClick = { vm.addDiscography(artist, groups); onDismiss() }) { Text(stringResource(R.string.next)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * The cover large over a blurred copy of itself, the song and a progress
 * line, the screen kept on; a tap closes it.
 */
@Composable
fun AmbientScreen(vm: AppViewModel, onClose: () -> Unit) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(onBack = onClose)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val track = vm.player.track
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            AsyncImage(
                model = track?.artUrl,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(48.dp),
                alpha = 0.55f,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                Cover(track?.artUrl, 300.dp, seed = track?.let { it.album.ifBlank { it.title } })
                Spacer(Modifier.height(24.dp))
                Text(track?.title.orEmpty(), color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(track?.artists.orEmpty(), color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
            }
        }
    }
}

/** For a playlist or an artist's bell: on rings when something new comes. */
@Composable
fun bellLabel(on: Boolean): String = stringResource(if (on) R.string.bell_on else R.string.bell_off)

