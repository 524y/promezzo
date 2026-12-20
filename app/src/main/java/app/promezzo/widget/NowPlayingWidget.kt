package app.promezzo.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.media3.common.Player
import app.promezzo.MainActivity
import app.promezzo.R
import app.promezzo.dsp.Preset
import app.promezzo.playback.DspController
import app.promezzo.playback.PlaybackService

/** ウィジェットに表示する再生の状態。 */
data class WidgetState(
    val title: String? = null,
    val subtitle: String? = null,
    /** 再生ボタンを「一時停止」の表示にするか（画面のボタンと同じく playWhenReady で判断する） */
    val showsPause: Boolean = false,
    val hasMedia: Boolean = false,
    val hasNext: Boolean = false,
) {
    companion object {
        fun of(player: Player): WidgetState {
            val meta = player.mediaMetadata
            return WidgetState(
                title = meta.title?.toString(),
                subtitle = listOfNotNull(meta.composer, meta.artist).joinToString(" / ").ifEmpty { null },
                showsPause = player.playWhenReady &&
                    player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE,
                hasMedia = player.mediaItemCount > 0,
                hasNext = player.hasNextMediaItem(),
            )
        }
    }
}

/**
 * ホーム画面のウィジェット：再生中の曲、前の曲・再生／一時停止・次の曲、プリセットの切り替え。
 *
 * 表示は再生サービスが状態の変化のたびに [update] で更新する。サービスが動いていないとき（再生するものがないとき）は
 * 「タップして promezzo を開く」と表示し、再生ボタンもアプリを開く。
 * ボタンの操作は [WidgetActionReceiver] が受け取り、同じプロセスの再生サービスの Player を直接操作する。
 */
class NowPlayingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        update(context)
    }

    companion object {
        /** 最後に表示した状態（同じ状態なら更新しない） */
        @Volatile
        private var lastState: Pair<WidgetState, Preset>? = null

        /** サービスが記録した最新の状態。サービスが止まっていれば初期状態 */
        @Volatile
        var state: WidgetState = WidgetState()
            private set

        /** 再生の状態が変わったときに呼ぶ。メインスレッドから呼ぶ。 */
        fun onStateChanged(context: Context, newState: WidgetState) {
            state = newState
            refresh(context)
        }

        /** 状態が前回の表示と違うときだけ更新する。 */
        fun refresh(context: Context) {
            DspController.init(context)
            val key = state to DspController.settings.value.preset
            if (key == lastState) return
            update(context)
        }

        /** すべてのウィジェットを現在の状態で描き直す。 */
        fun update(context: Context) {
            DspController.init(context)
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))
            val preset = DspController.settings.value.preset
            val s = state
            lastState = s to preset
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, render(context, s, preset))
        }

        private fun render(context: Context, s: WidgetState, preset: Preset): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_now_playing)
            val openApp = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            if (s.hasMedia) {
                views.setTextViewText(R.id.widget_title, s.title ?: context.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_subtitle, s.subtitle.orEmpty())
            } else {
                views.setTextViewText(R.id.widget_title, context.getString(R.string.app_name))
                views.setTextViewText(R.id.widget_subtitle, context.getString(R.string.widget_idle))
            }
            views.setTextViewText(R.id.widget_preset, preset.label)
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (s.showsPause) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            )
            views.setContentDescription(
                R.id.widget_play_pause,
                context.getString(if (s.showsPause) R.string.widget_pause else R.string.widget_play),
            )
            views.setOnClickPendingIntent(R.id.widget_info, openApp)
            views.setOnClickPendingIntent(R.id.widget_preset, action(context, WidgetActionReceiver.ACTION_PRESET))
            // 再生するものがなければ、再生ボタンはアプリを開く（曲はアプリで選ぶ）
            views.setOnClickPendingIntent(
                R.id.widget_play_pause,
                if (s.hasMedia) action(context, WidgetActionReceiver.ACTION_PLAY_PAUSE) else openApp,
            )
            views.setOnClickPendingIntent(R.id.widget_previous, action(context, WidgetActionReceiver.ACTION_PREVIOUS))
            views.setOnClickPendingIntent(R.id.widget_next, action(context, WidgetActionReceiver.ACTION_NEXT))
            views.setBoolean(R.id.widget_previous, "setEnabled", s.hasMedia)
            views.setBoolean(R.id.widget_next, "setEnabled", s.hasNext)
            views.setInt(R.id.widget_previous, "setImageAlpha", if (s.hasMedia) 255 else 80)
            views.setInt(R.id.widget_next, "setImageAlpha", if (s.hasNext) 255 else 80)
            return views
        }

        private fun action(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            Intent(context, WidgetActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** ウィジェットのボタンの操作を受け取る。 */
class WidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PRESET -> {
                DspController.init(context)
                val settings = DspController.settings.value
                val presets = Preset.entries
                val next = presets[(settings.preset.ordinal + 1) % presets.size]
                DspController.update(context, settings.copy(preset = next))
                NowPlayingWidget.refresh(context)
            }
            ACTION_PLAY_PAUSE, ACTION_NEXT, ACTION_PREVIOUS -> {
                // Player はメインスレッドで作られ、onReceive もメインスレッドで呼ばれる
                val player = PlaybackService.player
                if (player == null) {
                    // サービスが止まっている（再生するものがない）。表示を初期状態に戻し、次に押したらアプリを開く
                    NowPlayingWidget.onStateChanged(context, WidgetState())
                    return
                }
                when (intent.action) {
                    ACTION_PLAY_PAUSE -> if (WidgetState.of(player).showsPause) player.pause() else player.play()
                    ACTION_NEXT -> player.seekToNextMediaItem()
                    ACTION_PREVIOUS -> player.seekToPrevious()
                }
            }
        }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "app.promezzo.widget.PLAY_PAUSE"
        const val ACTION_NEXT = "app.promezzo.widget.NEXT"
        const val ACTION_PREVIOUS = "app.promezzo.widget.PREVIOUS"
        const val ACTION_PRESET = "app.promezzo.widget.PRESET"
    }
}
