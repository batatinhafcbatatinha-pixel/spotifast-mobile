package io.github.batatinha.spotifast.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.MarketPackage
import io.github.batatinha.spotifast.MarketExtensions
import io.github.batatinha.spotifast.NoteTarget
import io.github.batatinha.spotifast.Notice
import io.github.batatinha.spotifast.Song
import io.github.batatinha.spotifast.Collection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.ui.platform.ClipboardManager
import android.content.Context
import io.github.batatinha.spotifast.R
import io.github.batatinha.spotifast.SpicetifyColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A local catalogue plus explicit imports. Opening it never contacts a server. */
@Composable
fun MarketplaceDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf("all") }
    var installedOnly by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<MarketPackage>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    fun failure(e: Throwable) {
        message = if (e is ThemeException) context.getString(e.text, *e.args)
            else e.message ?: context.getString(R.string.market_invalid)
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            loading = true
            try {
                pending = withContext(Dispatchers.IO) {
                    val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: ""
                    val text = context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            require(out.size() + count <= MarketPackage.MAX_BYTES) { "Package exceeds 32 KiB." }
                            out.write(buffer, 0, count)
                        }
                        out.toString("UTF-8")
                    } ?: error(context.getString(R.string.market_invalid))
                    MarketPackage.parseFile(text, name)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failure(e)
            } finally {
                loading = false
            }
        }
    }
    pending.firstOrNull()?.let { p ->
        AlertDialog(onDismissRequest = { pending = emptyList() },
            title = { Text(if (pending.size == 1) p.name else stringResource(R.string.market_found_themes, pending.size)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (pending.size == 1) {
                    Text("${p.author} · v${p.version} · ${p.kind}")
                    Text(p.description)
                } else {
                    Text(p.author)
                    pending.forEach { Text("• ${it.name}") }
                }
                Text(stringResource(R.string.market_review))
                if (pending.size == 1 && p.kind == "extension") Text(if (p.action == "open_url") p.payload else p.action)
            } },
            confirmButton = { TextButton(onClick = {
                try { pending.forEach { vm.installPackage(it) } } catch (e: Exception) { failure(e) }
                pending = emptyList()
            }) { Text(stringResource(R.string.market_install)) } },
            dismissButton = { TextButton(onClick = { pending = emptyList() }) { Text(stringResource(R.string.cancel)) } })
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.marketplace), style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
                }
                Text(stringResource(R.string.market_intro), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(query, { query = it }, label = { Text(stringResource(R.string.market_search)) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("all" to R.string.market_all, "theme" to R.string.market_themes,
                        "extension" to R.string.market_extensions, "snippet" to R.string.market_snippets).forEach { (key, label) ->
                        FilterChip(kind == key, { kind = key }, label = { Text(stringResource(label)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(installedOnly, { installedOnly = !installedOnly }, label = { Text(stringResource(R.string.market_installed)) })
                    TextButton(enabled = !loading, onClick = { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text(stringResource(R.string.import_file)) }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                val entries = (vm.marketPackages + MarketPackage.featured).distinctBy { it.id }.filter {
                    (kind == "all" || kind == it.kind) && (!installedOnly || vm.marketPackages.any { p -> p.id == it.id }) &&
                        "${it.name} ${it.author} ${it.description}".contains(query.trim(), ignoreCase = true)
                }
                if (entries.isEmpty()) Text(stringResource(R.string.market_empty))
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(entries, key = { it.id }) { p ->
                        val installed = vm.marketPackages.any { it.id == p.id }
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(p.name, style = MaterialTheme.typography.titleMedium)
                                Text("${p.author} · v${p.version} · ${p.kind}", style = MaterialTheme.typography.labelMedium)
                                Text(p.description)
                                if (p.kind != "extension") {
                                    val preview = remember(p, palette) { p.applyTo(palette) }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf(preview.accent, preview.background, preview.surface,
                                            preview.raised, preview.track, preview.muted, preview.text).forEach { colour ->
                                            Box(Modifier.size(22.dp).background(colour, CircleShape))
                                        }
                                    }
                                }
                                if (p.kind == "extension") Text(
                                    when (p.action) {
                                        "open_url" -> p.payload
                                        "export_theme" -> stringResource(R.string.market_palette_permission)
                                        "export_color_ini" -> stringResource(R.string.market_ini_permission)
                                        "notes" -> stringResource(R.string.market_notes_permission)
                                        "song_stats" -> stringResource(R.string.market_stats_permission)
                                        "feature_shuffle" -> stringResource(R.string.market_feature_permission)
                                        "phrase_playlist" -> stringResource(R.string.market_phrase_permission)
                                        "adblock" -> stringResource(R.string.market_adblock_permission)
                                        else -> stringResource(R.string.market_copy_permission)
                                    }, style = MaterialTheme.typography.bodySmall)
                                if (p.kind == "extension") placeText(p.action)?.let {
                                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall)
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    if (p.kind == "extension") {
                                        // Extensions are off until switched on; the switch applies at once.
                                        val on = installed && p.id in vm.enabledExtensions
                                        TextButton(onClick = { vm.setExtensionEnabled(p, !on); message = vm.notice?.text }) {
                                            Text(stringResource(if (on) R.string.market_disable else R.string.market_enable))
                                        }
                                        if (on && p.action !in setOf("feature_shuffle", "adblock")) TextButton(onClick = {
                                            try {
                                                val track = vm.player.track?.let { NoteTarget(it.uri, it.title, it.artists) }
                                                runExtension(vm, p, context, clipboard, palette, track)?.let { message = it }
                                            } catch (e: Exception) { failure(e) }
                                        }) { Text(stringResource(R.string.market_run)) }
                                    } else if (!installed) {
                                        TextButton(onClick = { pending = listOf(p) }) { Text(stringResource(R.string.market_install)) }
                                    } else {
                                        TextButton(onClick = {
                                            if (p.kind == "theme") message = vm.importTheme(p.payload) else vm.toggleSnippet(p.id)
                                        }) { Text(stringResource(when {
                                            p.kind == "theme" -> R.string.market_apply
                                            p.id in vm.activeSnippets -> R.string.market_disable
                                            else -> R.string.market_enable
                                        })) }
                                    }
                                    if (installed) {
                                        TextButton(onClick = { vm.uninstallPackage(p.id) }) { Text(stringResource(R.string.market_remove)) }
                                        TextButton(onClick = {
                                            clipboard.setText(AnnotatedString(p.json().toString(2)))
                                            message = context.getString(R.string.market_copied)
                                        }) { Text(stringResource(R.string.copy)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Where a switched-on extension shows, as said on its card. */
private fun placeText(action: String): Int? = when (MarketExtensions.place(action)) {
    MarketExtensions.Place.SongMenu -> R.string.market_place_song
    MarketExtensions.Place.PlaylistMenu -> R.string.market_place_playlist
    MarketExtensions.Place.LibraryMenu -> R.string.market_place_library
    MarketExtensions.Place.Nowhere -> null
}

/**
 * Runs an extension on [song] (null when there is none) and returns what to
 * say, or null when it opens something instead. Throws when it needs a song.
 */
internal fun runExtension(vm: AppViewModel, p: MarketPackage, context: Context, clipboard: ClipboardManager,
                          palette: Palette, song: NoteTarget?): String? {
    fun needSong(): NoteTarget = song ?: error(context.getString(R.string.market_no_track))
    val copied = context.getString(R.string.market_copied)
    return when (p.action) {
        "export_theme" -> { clipboard.setText(AnnotatedString(palette.toJson("My theme").toString(2))); copied }
        "export_color_ini" -> { clipboard.setText(AnnotatedString(SpicetifyColors.toIni(palette, p.payload))); copied }
        "phrase_playlist" -> { vm.phrasing = true; null }
        "adblock" -> context.getString(R.string.market_adblock_on)
        "feature_shuffle" -> context.getString(R.string.market_place_playlist)
        "notes" -> { vm.noting = needSong(); null }
        "song_stats" -> { val s = needSong(); vm.showSongStats(s.uri, s.title); null }
        "open_url" -> {
            val s = needSong()
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.render(s.title, s.artists))))
            null
        }
        else -> { val s = needSong(); clipboard.setText(AnnotatedString(p.render(s.title, s.artists))); copied }
    }
}

/** Switched-on extensions that act on a song, in that song's menu. */
@Composable
fun ExtensionSongItems(vm: AppViewModel, song: Song, close: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val palette = LocalPalette.current
    vm.activeExtensions.filter { MarketExtensions.place(it.action) == MarketExtensions.Place.SongMenu }.forEach { p ->
        if (p.action == "song_stats" && !song.uri.startsWith("spotify:track:")) return@forEach
        DropdownMenuItem(
            text = { Text(p.name) },
            leadingIcon = { Icon(Icons.Default.Extension, null) },
            onClick = {
                close()
                try {
                    runExtension(vm, p, context, clipboard, palette, NoteTarget(song.uri, song.name, song.artists))
                        ?.let { vm.notice = Notice(it) }
                } catch (e: Exception) {
                    vm.notice = Notice(e.message ?: context.getString(R.string.market_invalid))
                }
            },
        )
    }
}

/** Switched-on extensions that act on a playlist's songs (Feature Shuffle). */
@Composable
fun ExtensionPlaylistItems(vm: AppViewModel, collection: Collection, songs: List<Song>, close: () -> Unit) {
    vm.activeExtensions.filter { MarketExtensions.place(it.action) == MarketExtensions.Place.PlaylistMenu }.forEach { p ->
        DropdownMenuItem(
            text = { Text(p.name) },
            leadingIcon = { Icon(Icons.Default.Extension, null) },
            enabled = songs.isNotEmpty(),
            onClick = { close(); vm.featureShuffle(collection, songs) },
        )
    }
}

/** Switched-on extensions that need no song (Format colors, Phrase to Playlist), in Library's menu. */
@Composable
fun ExtensionLibraryItems(vm: AppViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val palette = LocalPalette.current
    vm.activeExtensions.filter { MarketExtensions.place(it.action) == MarketExtensions.Place.LibraryMenu }.forEach { p ->
        DropdownMenuItem(
            text = { Text(p.name) },
            leadingIcon = { Icon(Icons.Default.Extension, null) },
            onClick = {
                close()
                runExtension(vm, p, context, clipboard, palette, null)?.let { vm.notice = Notice(it) }
            },
        )
    }
}

/** The windows extensions open: a song's note, Song Stats, and Phrase to Playlist's phrase. */
@Composable
fun MarketDialogs(vm: AppViewModel) {
    vm.noting?.let { target ->
        var note by remember(target.uri) { mutableStateOf(vm.songNotes[target.uri].orEmpty()) }
        val saved = stringResource(R.string.market_saved)
        AlertDialog(onDismissRequest = { vm.noting = null },
            title = { Text(stringResource(R.string.market_notes_title, target.title)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(target.artists, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(note, { if (it.length <= io.github.batatinha.spotifast.SongNotes.MAX_NOTE) note = it },
                    label = { Text(stringResource(R.string.market_notes_hint)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
            } },
            confirmButton = { TextButton(onClick = {
                vm.setSongNote(target.uri, note)
                vm.noting = null
                vm.notice = Notice(saved)
            }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { vm.noting = null }) { Text(stringResource(R.string.cancel)) } })
    }
    vm.songStats?.let { stats ->
        AlertDialog(onDismissRequest = { vm.songStats = null },
            title = { Text(stringResource(R.string.market_song_stats)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stats.title, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (stats.loading) CircularProgressIndicator()
                stats.song?.let { song ->
                    if (song.popularity >= 0) StatRow(R.string.market_stat_popularity, "${song.popularity}/100")
                    song.releaseDate?.let { StatRow(R.string.market_stat_released, it) }
                }
                stats.features?.let { f ->
                    f.key?.let { StatRow(R.string.market_stat_key, "$it " + stringResource(if (f.major) R.string.market_major else R.string.market_minor)) }
                    StatRow(R.string.market_stat_tempo, "${f.tempo} BPM")
                    StatRow(R.string.market_stat_time_signature, "${f.timeSignature}/4")
                    StatRow(R.string.market_stat_loudness, "${f.loudness} dB")
                    StatRow(R.string.market_stat_danceability, "${f.danceability}%")
                    StatRow(R.string.market_stat_energy, "${f.energy}%")
                    StatRow(R.string.market_stat_valence, "${f.valence}%")
                    StatRow(R.string.market_stat_acousticness, "${f.acousticness}%")
                    StatRow(R.string.market_stat_instrumentalness, "${f.instrumentalness}%")
                    StatRow(R.string.market_stat_liveness, "${f.liveness}%")
                    StatRow(R.string.market_stat_speechiness, "${f.speechiness}%")
                }
                stats.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            } },
            confirmButton = { TextButton(onClick = { vm.songStats = null }) { Text(stringResource(R.string.close)) } })
    }
    if (vm.phrasing) {
        var phrase by rememberSaveable { mutableStateOf("") }
        AlertDialog(onDismissRequest = { vm.phrasing = false },
            title = { Text(stringResource(R.string.market_phrase_title)) },
            text = { OutlinedTextField(phrase, { if (it.length <= 300) phrase = it },
                label = { Text(stringResource(R.string.market_phrase_hint)) }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(enabled = phrase.isNotBlank(), onClick = {
                vm.phrasing = false
                vm.phraseToPlaylist(phrase)
            }) { Text(stringResource(R.string.market_phrase_create)) } },
            dismissButton = { TextButton(onClick = { vm.phrasing = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
private fun StatRow(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
