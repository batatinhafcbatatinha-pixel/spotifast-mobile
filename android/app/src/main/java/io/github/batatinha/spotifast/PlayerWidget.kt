package io.github.batatinha.spotifast

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.util.concurrent.Executors

/**
 * The home screen widget: the song playing on this phone, with previous,
 * play or pause, and next. The buttons go straight to the Rust core; the
 * player and the app redraw it whenever the song or its state changes.
 */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val cmd = when (intent.action) {
            ACTION_TOGGLE -> "toggle"
            ACTION_NEXT -> "next"
            ACTION_PREV -> "prev"
            else -> return super.onReceive(context, intent)
        }
        val pending = goAsync()
        io.execute {
            try {
                runCatching { Playback.command("""{"cmd":"$cmd"}""") }
                Thread.sleep(400)
                refresh(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val ACTION_TOGGLE = "io.github.batatinha.spotifast.widget.TOGGLE"
        private const val ACTION_NEXT = "io.github.batatinha.spotifast.widget.NEXT"
        private const val ACTION_PREV = "io.github.batatinha.spotifast.widget.PREV"
        private val io = Executors.newSingleThreadExecutor()
        private var shown: Pair<String?, Boolean>? = null

        /** Reads the player's state and redraws every widget with it. */
        fun refresh(context: Context) {
            val state = runCatching { PlayerState.parse(Playback.state()) }.getOrDefault(PlayerState())
            render(context, state, force = true)
        }

        /** Redraws the widgets when the song or play state differs from what they show. */
        fun render(context: Context, state: PlayerState, force: Boolean = false) {
            val now = state.track?.uri to state.playing
            if (!force && now == shown) return
            shown = now
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.widget_player)
            val track = state.track
            views.setTextViewText(R.id.widget_title, track?.title ?: context.getString(R.string.nothing_playing))
            views.setTextViewText(R.id.widget_artist, track?.artists ?: context.getString(R.string.app_name))
            views.setImageViewResource(
                R.id.widget_toggle,
                if (state.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )
            views.setOnClickPendingIntent(R.id.widget_toggle, action(context, ACTION_TOGGLE, 1))
            views.setOnClickPendingIntent(R.id.widget_next, action(context, ACTION_NEXT, 2))
            views.setOnClickPendingIntent(R.id.widget_prev, action(context, ACTION_PREV, 3))
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            manager.updateAppWidget(ids, views)
        }

        private fun action(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getBroadcast(
            context,
            code,
            Intent(context, PlayerWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
