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
import io.github.batatinha.spotifast.NowPlaying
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
    var noting by remember { mutableStateOf<NowPlaying?>(null) }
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
    noting?.let { track ->
        var note by remember(track.uri) { mutableStateOf(vm.songNotes[track.uri].orEmpty()) }
        AlertDialog(onDismissRequest = { noting = null },
            title = { Text(stringResource(R.string.market_notes_title, track.title)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(track.artists, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(note, { if (it.length <= io.github.batatinha.spotifast.SongNotes.MAX_NOTE) note = it },
                    label = { Text(stringResource(R.string.market_notes_hint)) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp))
            } },
            confirmButton = { TextButton(onClick = {
                vm.setSongNote(track.uri, note)
                message = context.getString(R.string.market_saved)
                noting = null
            }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { noting = null }) { Text(stringResource(R.string.cancel)) } })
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
                                        else -> stringResource(R.string.market_copy_permission)
                                    }, style = MaterialTheme.typography.bodySmall)
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    if (!installed) {
                                        TextButton(onClick = { pending = listOf(p) }) { Text(stringResource(R.string.market_install)) }
                                    } else {
                                        TextButton(onClick = {
                                            try {
                                                when (p.kind) {
                                                    "theme" -> message = vm.importTheme(p.payload)
                                                    "snippet" -> vm.toggleSnippet(p.id)
                                                    "extension" -> {
                                                        val track = vm.player.track
                                                        when (p.action) {
                                                            "export_theme" -> clipboard.setText(AnnotatedString(palette.toJson("My theme").toString(2)))
                                                            "export_color_ini" -> clipboard.setText(AnnotatedString(SpicetifyColors.toIni(palette, p.payload)))
                                                            "notes" -> {
                                                                check(track != null) { context.getString(R.string.market_no_track) }
                                                                noting = track
                                                            }
                                                            "open_url" -> {
                                                                check(track != null) { context.getString(R.string.market_no_track) }
                                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.render(track.title, track.artists))))
                                                            }
                                                            else -> {
                                                                check(track != null) { context.getString(R.string.market_no_track) }
                                                                clipboard.setText(AnnotatedString(p.render(track.title, track.artists)))
                                                            }
                                                        }
                                                        if (p.action != "open_url" && p.action != "notes") message = context.getString(R.string.market_copied)
                                                    }
                                                }
                                            } catch (e: Exception) { failure(e) }
                                        }) { Text(stringResource(when {
                                            p.kind == "extension" -> R.string.market_run
                                            p.kind == "theme" -> R.string.market_apply
                                            p.id in vm.activeSnippets -> R.string.market_disable
                                            else -> R.string.market_enable
                                        })) }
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
