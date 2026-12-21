package app.promezzo.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.promezzo.dsp.ProcessingLevel
import app.promezzo.playback.DspController
import app.promezzo.widget.NowPlayingWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * クイック設定のタイル。押すたびに処理の強さを 0 → 1 → 2 → 3 → 4 → 0 の順に切り替える。
 * 0（処理なし）のときはタイルを非アクティブの表示にする。
 */
class LevelTileService : TileService() {

    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        DspController.init(this)
        scope?.cancel()
        // パネルを開いている間に、アプリやウィジェットで強さを変えても表示を合わせる
        scope = MainScope().also { s ->
            s.launch { DspController.settings.collect { render(it.level) } }
        }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
    }

    override fun onClick() {
        DspController.init(this)
        val settings = DspController.settings.value
        val next = settings.withLevel(ProcessingLevel.next(settings.level))
        DspController.update(this, next)
        NowPlayingWidget.refresh(this)
        render(next.level)
    }

    private fun render(level: Int) {
        val tile = qsTile ?: return
        tile.subtitle = "$level ${ProcessingLevel.label(level)}"
        tile.state = if (level == ProcessingLevel.OFF) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.updateTile()
    }

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        super.onDestroy()
    }
}
