package io.github.batatinha.spotifast

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Checks, about twice a day while the phone has a network, the artists
 * and playlists the listener rang the bell on: a new release, or new
 * songs in a playlist, becomes a notification. What was seen is kept in
 * the app's preferences, so each is told once.
 */
class Watcher : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            runCatching { check(this@Watcher) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val JOB = 7301
        private const val CHANNEL = "watch"

        private fun prefs(context: Context) = context.getSharedPreferences("view", Context.MODE_PRIVATE)

        /** Schedules the checks while anything is watched, and stops them when nothing is. */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val p = prefs(context)
            val any = Watched.mapFrom(p.getString("watch_artists", null)).isNotEmpty() ||
                Watched.mapFrom(p.getString("watch_playlists", null)).isNotEmpty()
            if (!any) {
                scheduler.cancel(JOB)
                return
            }
            if (scheduler.getPendingJob(JOB) != null) return
            scheduler.schedule(
                JobInfo.Builder(JOB, ComponentName(context, Watcher::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(12 * 60 * 60 * 1000L)
                    .setPersisted(true)
                    .build(),
            )
        }

        /** What an artist has out now, to compare later. */
        suspend fun releasesNow(artistUri: String): List<Collection> =
            Spotify.newestReleases(artistUri.removePrefix("spotify:artist:"))

        suspend fun check(context: Context) {
            val p = prefs(context)
            val artists = Watched.mapFrom(p.getString("watch_artists", null)).toMutableMap()
            for ((uri, watched) in artists.toMap()) {
                val now = runCatching { releasesNow(uri) }.getOrNull() ?: continue
                val fresh = now.filter { it.uri !in watched.seen }
                fresh.take(3).forEach { notify(context, it.uri, context.getString(R.string.new_release_from, watched.name), it.name) }
                artists[uri] = watched.copy(seen = (watched.seen + now.map { it.uri }).distinct().takeLast(200))
            }
            val playlists = Watched.mapFrom(p.getString("watch_playlists", null)).toMutableMap()
            for ((id, watched) in playlists.toMap()) {
                val (snapshot, name, total) = runCatching { Spotify.playlistSnapshot(id) }.getOrNull() ?: continue
                val before = watched.seen.getOrNull(1)?.toIntOrNull() ?: total
                if (snapshot != watched.seen.firstOrNull() && total > before) {
                    notify(
                        context,
                        "spotify:playlist:$id",
                        name.ifBlank { watched.name },
                        context.resources.getQuantityString(R.plurals.new_songs_in_playlist, total - before, total - before),
                    )
                }
                playlists[id] = Watched(name.ifBlank { watched.name }, listOf(snapshot, total.toString()))
            }
            p.edit()
                .putString("watch_artists", Watched.store(artists))
                .putString("watch_playlists", Watched.store(playlists))
                .apply()
        }

        private fun notify(context: Context, uri: String, title: String, text: String) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.watch_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
            val open = PendingIntent.getActivity(
                context,
                uri.hashCode(),
                Intent(context, MainActivity::class.java).putExtra("open_uri", uri).putExtra("open_name", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(uri.hashCode(), notification) }
        }
    }
}
