package io.github.batatinha.spotifast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.Collection
import io.github.batatinha.spotifast.R

/**
 * A playlist's name, description and visibility: for a new playlist, or to
 * edit one. [onCover], when given, offers to change its picture.
 */
@Composable
fun PlaylistFormDialog(
    title: String,
    confirm: String,
    name: String = "",
    description: String = "",
    public: Boolean = false,
    onCover: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, description: String, public: Boolean) -> Unit,
) {
    var newName by rememberSaveable { mutableStateOf(name) }
    var newDescription by rememberSaveable { mutableStateOf(description) }
    var isPublic by rememberSaveable { mutableStateOf(public) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it.take(100) },
                    label = { Text(stringResource(R.string.playlist_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = newDescription,
                    onValueChange = { newDescription = it.take(300).replace("\n", " ") },
                    label = { Text(stringResource(R.string.playlist_description)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.playlist_public))
                        Text(
                            stringResource(R.string.playlist_public_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                }
                if (onCover != null) {
                    OutlinedButton(onClick = onCover) {
                        Icon(Icons.Default.Image, null)
                        Text("  " + stringResource(R.string.change_cover))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(newName, newDescription, isPublic) },
                enabled = newName.isNotBlank(),
            ) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Asks before removing [count] playlists or albums from the library. */
@Composable
fun ConfirmRemoveDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.remove_from_library_title, count, count)) },
        text = { Text(stringResource(R.string.remove_from_library_text)) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(stringResource(R.string.remove)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Where to add [vm.adding]: Liked Songs and every playlist the account may
 * edit, several at once, or a new playlist made with them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(vm: AppViewModel) {
    val uris = vm.adding ?: return
    val close = { vm.adding = null }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var find by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        PlaylistFormDialog(
            title = stringResource(R.string.new_playlist),
            confirm = stringResource(R.string.create),
            onDismiss = { creating = false },
        ) { name, description, public ->
            creating = false
            vm.createPlaylist(name, description, public, uris)
            close()
        }
    }
    val targets = listOf(vm.liked) + vm.editablePlaylists
    val shown = targets.filter { find.isBlank() || it.name.contains(find.trim(), ignoreCase = true) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.9f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { creating = true }) { Text(stringResource(R.string.new_playlist)) }
            }
            Text(
                pluralStringResource(R.plurals.add_songs_to, uris.size, uris.size),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            OutlinedTextField(
                value = find,
                onValueChange = { find = it },
                placeholder = { Text(stringResource(R.string.find_playlist)) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.uri }) { target ->
                    val on = target.uri in chosen
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { chosen = if (on) chosen - target.uri else chosen + target.uri }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(target.imageUrl, 52.dp, liked = target.kind == Collection.Kind.Liked)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (target.kind == Collection.Kind.Liked) stringResource(R.string.liked_songs) else target.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (target.kind != Collection.Kind.Liked) {
                                Text(
                                    pluralStringResource(R.plurals.song_count, target.total, target.total),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            if (on) Icons.Default.CheckCircle else Icons.Default.AddCircleOutline,
                            null,
                            tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Button(
                onClick = {
                    vm.addToPlaylists(targets.filter { it.uri in chosen }, uris)
                    close()
                },
                enabled = chosen.isNotEmpty(),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(16.dp),
            ) { Text(stringResource(R.string.done)) }
        }
    }
}

/**
 * Changes a song stored on the phone: its title, artist, album and cover.
 * Spotifast shows the change at once, and writes it into the file when
 * Android allows, so other music apps show it too.
 */
@Composable
fun LocalSongDialog(vm: AppViewModel, song: io.github.batatinha.spotifast.Song, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(song.name) }
    var artist by rememberSaveable { mutableStateOf(song.artists) }
    var album by rememberSaveable { mutableStateOf(song.album) }
    var picture by remember { mutableStateOf<android.net.Uri?>(null) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { picture = it ?: picture }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Android asks the listener before an app changes a file it did not make.
    val allow = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) vm.writeLocalFile(song, title, artist, album, picture)
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_song_info)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(stringResource(R.string.song_title)) }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text(stringResource(R.string.artist)) }, singleLine = true)
                OutlinedTextField(album, { album = it }, label = { Text(stringResource(R.string.song_album)) }, singleLine = true)
                OutlinedButton(onClick = {
                    pick.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                        ),
                    )
                }) {
                    Icon(Icons.Default.Image, null)
                    Text("  " + stringResource(if (picture != null) R.string.cover_chosen else R.string.change_cover))
                }
                Text(
                    stringResource(R.string.local_edit_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                vm.editLocal(song, title, artist, album, picture)
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    val request = android.provider.MediaStore.createWriteRequest(
                        context.contentResolver,
                        listOf(io.github.batatinha.spotifast.LocalMusic.contentUri(song)),
                    )
                    allow.launch(androidx.activity.result.IntentSenderRequest.Builder(request.intentSender).build())
                } else {
                    // Older Android lets the app write where it can read.
                    vm.writeLocalFile(song, title, artist, album, picture)
                    onDismiss()
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
