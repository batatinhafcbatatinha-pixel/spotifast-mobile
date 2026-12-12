package io.github.batatinha.spotifast.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.batatinha.spotifast.AppViewModel
import io.github.batatinha.spotifast.R
import io.github.batatinha.spotifast.SpotifyApp

/**
 * The steps that let Spotifast control the Spotify app: Spotify accepts an
 * app only when its package and signing fingerprint are in the dashboard.
 */
@Composable
fun SpotifyAppSetupDialog(vm: AppViewModel) {
    if (!vm.spotifyAppSetup) return
    val context = LocalContext.current
    val packageName = context.packageName
    val fingerprint = remember { SpotifyApp.fingerprint(context) }
    AlertDialog(
        onDismissRequest = { vm.spotifyAppSetup = false },
        title = { Text(stringResource(R.string.spotify_app_setup_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.spotify_app_setup_text))
                CopyLine(stringResource(R.string.spotify_app_setup_package), packageName)
                CopyLine(
                    stringResource(R.string.spotify_app_setup_fingerprint),
                    fingerprint ?: stringResource(R.string.spotify_app_setup_unknown),
                    copyable = fingerprint != null,
                )
                Text(stringResource(R.string.spotify_app_setup_redirect))
                CopyLine(null, REDIRECT_URI)
                Text(stringResource(R.string.spotify_app_setup_users), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.retrySpotifyApp() }) { Text(stringResource(R.string.spotify_app_setup_connect)) }
        },
        dismissButton = {
            TextButton(onClick = { vm.spotifyAppSetup = false }) { Text(stringResource(R.string.close)) }
        },
    )
}

@Composable
private fun CopyLine(label: String?, value: String, copyable: Boolean = true) {
    val clipboard = LocalClipboardManager.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (label != null) Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
            Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        if (copyable) {
            TextButton(onClick = { clipboard.setText(AnnotatedString(value)) }) { Text(stringResource(R.string.copy)) }
        }
    }
}
