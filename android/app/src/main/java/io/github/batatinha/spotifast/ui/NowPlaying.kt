package io.github.batatinha.spotifast.ui

import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.R
import io.github.batatinha.spotifast.SLEEP_END_OF_SONG
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext

private fun time(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
fun NowPlayingScreen(vm: AppViewModel) {
    val state = vm.player
    val track = state.track
    val position = rememberPosition(vm)
    var dragging by remember { mutableStateOf<Float?>(null) }
    var sheet by remember { mutableStateOf<NowPlayingSheet?>(null) }
    var menu by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(track?.uri) { track?.uri?.let(vm::checkLiked) }
    sheet?.let { NowPlayingSheetContent(vm, it) { sheet = null } }
    if (timer) SleepTimerDialog(vm) { timer = false }
    var ambient by remember { mutableStateOf(false) }
    if (ambient) AmbientScreen(vm) { ambient = false }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.showNowPlaying = false }) {
                Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.close))
            }
            Text(
                if (state.activeClient.isNotEmpty()) {
                    stringResource(R.string.playing_from, state.activeClient)
                } else {
                    stringResource(R.string.now_playing)
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                vm.sleepAt?.let { stringResource(R.string.sleep_timer_on) } ?: stringResource(R.string.sleep_timer),
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.Bedtime, null) },
                        onClick = { menu = false; timer = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.full_screen)) },
                        leadingIcon = { Icon(Icons.Default.Fullscreen, null) },
                        onClick = { menu = false; ambient = true },
                    )
                    if (track != null && track.uri.startsWith("spotify:track:")) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.start_radio)) },
                            leadingIcon = { Icon(Icons.Default.Radio, null) },
                            onClick = { menu = false; vm.startRadio(track.uri) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.add_to_playlist)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                            onClick = { menu = false; vm.showNowPlaying = false; vm.adding = listOf(track.uri) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share)) },
                            leadingIcon = { Icon(Icons.Default.Share, null) },
                            onClick = { menu = false; share(context, track.uri, track.title) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.credits)) },
                            leadingIcon = { Icon(Icons.Default.Info, null) },
                            onClick = { menu = false; vm.showCredits(track.uri, track.title) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Surface),
            contentAlignment = Alignment.Center,
        ) {
            val art = track?.artUrl
            if (art != null) {
                AsyncImage(art, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Default.MusicNote, null, Modifier.size(96.dp), tint = Muted)
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            track?.title ?: stringResource(R.string.nothing_playing),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        // The first artist's name opens their page.
        val firstArtist = track?.artistUris?.firstOrNull()
        Text(
            track?.artists ?: "",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().then(
                if (firstArtist != null) {
                    Modifier.clickable { vm.openArtist(firstArtist, track.artistNames.firstOrNull() ?: "") }
                } else {
                    Modifier
                },
            ),
        )
        Spacer(Modifier.height(16.dp))
        val duration = (track?.durationMs ?: 0L).coerceAtLeast(1L)
        Slider(
            value = dragging ?: (position.toFloat() / duration).coerceIn(0f, 1f),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { vm.seek((it * duration).toLong()) }
                dragging = null
            },
            enabled = track != null,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.onSurface,
                activeTrackColor = Green,
                inactiveTrackColor = Track,
            ),
        )
        Row(Modifier.fillMaxWidth()) {
            val shown = dragging?.let { (it * duration).toLong() } ?: position
            Text(time(shown), style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.weight(1f))
            Text(time(track?.durationMs ?: 0), style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.setShuffle(!state.shuffle) }) {
                Icon(Icons.Default.Shuffle, stringResource(R.string.shuffle), tint = if (state.shuffle) Green else Muted)
            }
            IconButton(onClick = vm::previous, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Default.SkipPrevious, stringResource(R.string.previous), Modifier.size(36.dp))
            }
            FilledIconButton(onClick = vm::toggle, modifier = Modifier.size(72.dp)) {
                if (state.loading) {
                    CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 3.dp)
                } else {
                    Icon(
                        if (state.playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        stringResource(R.string.play_or_pause),
                        Modifier.size(40.dp),
                    )
                }
            }
            IconButton(onClick = vm::next, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Default.SkipNext, stringResource(R.string.next), Modifier.size(36.dp))
            }
            IconButton(onClick = vm::cycleRepeat) {
                Icon(
                    if (state.repeat == "track") Icons.Default.RepeatOne else Icons.Default.Repeat,
                    stringResource(R.string.repeat),
                    tint = if (state.repeat == "off") Muted else Green,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { sheet = NowPlayingSheet.Devices }) {
                Icon(Icons.Default.Devices, stringResource(R.string.devices), tint = Muted)
            }
            IconButton(onClick = { sheet = NowPlayingSheet.Lyrics }, enabled = track?.uri?.startsWith("spotify:track:") == true) {
                Icon(Icons.Default.Lyrics, stringResource(R.string.lyrics), tint = Muted)
            }
            IconButton(onClick = { sheet = NowPlayingSheet.Queue }) {
                Icon(Icons.AutoMirrored.Filled.QueueMusic, stringResource(R.string.queue), tint = Muted)
            }
            val liked = track?.uri?.let { vm.likedSongs[it] }
            IconButton(onClick = { track?.uri?.let { vm.setLiked(it, liked != true) } }, enabled = liked != null) {
                Icon(
                    if (liked == true) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    stringResource(if (liked == true) R.string.remove_from_liked else R.string.add_to_liked),
                    tint = if (liked == true) Green else Muted,
                )
            }
        }
        state.error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
    }
}

private enum class NowPlayingSheet { Lyrics, Queue, Devices }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingSheetContent(vm: AppViewModel, sheet: NowPlayingSheet, onDismiss: () -> Unit) {
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).padding(horizontal = 16.dp)) {
            when (sheet) {
                NowPlayingSheet.Lyrics -> LyricsView(vm)
                NowPlayingSheet.Queue -> QueueView(vm)
                NowPlayingSheet.Devices -> DevicesView(vm, onDismiss)
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
}

/** The song's lyrics, the line being sung lit and kept in view when Spotify times them. */
@Composable
private fun LyricsView(vm: AppViewModel) {
    val uri = vm.player.track?.uri ?: return
    LaunchedEffect(uri) { vm.loadLyrics(uri) }
    SheetTitle(stringResource(R.string.lyrics))
    val lines = vm.lyrics?.takeIf { it.first == uri }?.second
    when {
        lines == null -> CircularProgressIndicator()
        lines.isEmpty() -> Text(stringResource(R.string.no_lyrics), color = Muted)
        else -> {
            val position = rememberPosition(vm)
            val currentLine = lines.indexOfLast { it.startMs != null && it.startMs <= position }
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(currentLine) { if (currentLine > 2) list.animateScrollToItem(currentLine - 2) }
            androidx.compose.foundation.lazy.LazyColumn(state = list) {
                items(lines.size) { i ->
                    val line = lines[i]
                    Text(
                        line.words.ifEmpty { "♪" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            line.startMs == null -> MaterialTheme.colorScheme.onSurface
                            i == currentLine -> MaterialTheme.colorScheme.onSurface
                            else -> Muted
                        },
                        modifier = Modifier
                            .padding(vertical = 6.dp)
                            .clickable(enabled = line.startMs != null) { line.startMs?.let(vm::seek) },
                    )
                }
            }
        }
    }
}

/** What plays now and what Spotify has queued after it. */
@Composable
private fun QueueView(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.loadQueue() }
    SheetTitle(stringResource(R.string.queue))
    val songs = vm.queueSongs
    if (!songs.isNullOrEmpty()) {
        val left = songs.sumOf { it.durationMs } - vm.player.positionNow()
        Text(stringResource(R.string.time_left, durationText(left.coerceAtLeast(0))), color = Muted, style = MaterialTheme.typography.bodySmall)
        androidx.compose.material3.TextButton(onClick = { vm.saveQueue(songs) }) { Text(stringResource(R.string.save_queue_as_playlist)) }
    }
    when {
        songs == null -> CircularProgressIndicator()
        songs.isEmpty() -> Text(stringResource(R.string.queue_empty), color = Muted)
        else -> androidx.compose.foundation.lazy.LazyColumn {
            items(songs.size) { i ->
                val song = songs[i]
                if (i == 1) {
                    Text(stringResource(R.string.next_up), style = MaterialTheme.typography.labelLarge, color = Muted, modifier = Modifier.padding(vertical = 8.dp))
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(song.imageUrl, 44.dp, seed = song.album.ifBlank { song.name })
                    Spacer(Modifier.size(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(song.name, color = if (i == 0) Green else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(song.artists, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** The account's Spotify Connect devices; one tapped plays there. */
@Composable
private fun DevicesView(vm: AppViewModel, onDismiss: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadDevices() }
    SheetTitle(stringResource(R.string.devices))
    val devices = vm.devices
    when {
        devices == null -> CircularProgressIndicator()
        devices.isEmpty() -> Text(stringResource(R.string.no_devices), color = Muted)
        else -> devices.forEach { device ->
            val active = device.optBoolean("is_active")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !active && device.optString("id").isNotEmpty()) {
                        vm.playOn(device.optString("id"))
                        onDismiss()
                    }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Devices, null, tint = if (active) Green else Muted)
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(device.optString("name"), color = if (active) Green else MaterialTheme.colorScheme.onSurface)
                    Text(device.optString("type"), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
        }
    }
}

/** Pauses after a while, or at the end of the song. */
@Composable
private fun SleepTimerDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val choices = listOf(15, 30, 45, 60, SLEEP_END_OF_SONG)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sleep_timer)) },
        text = {
            Column {
                vm.sleepAt?.let { at ->
                    val songsLeft = vm.sleepSongsLeft
                    Text(
                        if (songsLeft != null && songsLeft > 1) {
                            androidx.compose.ui.res.pluralStringResource(R.plurals.sleep_after_songs_left, songsLeft, songsLeft)
                        } else if (at == SLEEP_END_OF_SONG.toLong()) {
                            stringResource(R.string.sleep_at_end_of_song)
                        } else {
                            stringResource(R.string.sleep_in, ((at - System.currentTimeMillis()) / 60_000 + 1).toInt())
                        },
                        color = Green,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                choices.forEach { minutes ->
                    Text(
                        if (minutes == SLEEP_END_OF_SONG) stringResource(R.string.end_of_song) else stringResource(R.string.duration_minutes, minutes),
                        modifier = Modifier.fillMaxWidth().clickable { vm.setSleep(minutes); onDismiss() }.padding(vertical = 12.dp),
                    )
                }
                listOf(3, 5, 10).forEach { count ->
                    Text(
                        androidx.compose.ui.res.pluralStringResource(R.plurals.after_songs, count, count),
                        modifier = Modifier.fillMaxWidth().clickable { vm.setSleep(null, count); onDismiss() }.padding(vertical = 12.dp),
                    )
                }
                Text(
                    stringResource(R.string.sleep_fades),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            if (vm.sleepAt != null) {
                androidx.compose.material3.TextButton(onClick = { vm.setSleep(null); onDismiss() }) { Text(stringResource(R.string.turn_off_timer)) }
            }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
