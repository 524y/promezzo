package app.promezzo.playback

import android.util.Log
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player

/**
 * 再生できない曲（削除された、壊れている、対応していない形式など）があったら、[report] で知らせて次の曲に進む。
 *
 * Player はエラーが起きると止まり（STATE_IDLE）、prepare するまで再生しない。エラーのときの現在の曲は、失敗した曲になっている
 * （先読みで失敗したときも、Player は失敗した曲に移ってから知らせる。Media3 1.11.1 の ExoPlayerImplInternal で確認した）。
 *
 * 次の場合は進まずに止まる。
 * - 曲だけの問題ではないとき（[FailureReason.fileSpecific] が false）
 * - 一時停止中（ユーザーが再生を押したときに、もう一度試す）
 * - 次の曲がないとき
 * - [LIMIT] 曲続けて失敗したとき（SD カードを外したときなど、残りの曲もすべて失敗する場合に、キューの最後まで進まないように）
 */
class FailedTrackSkipper(
    private val player: Player,
    private val report: (PlaybackFailure) -> Unit = PlaybackFailures::report,
) : Player.Listener {

    /** 1 曲も鳴らせないまま、続けて失敗した数 */
    private var consecutive = 0

    override fun onPlayerError(error: PlaybackException) {
        val reason = FailureReason.of(error.errorCode)
        consecutive++
        val skip = reason.fileSpecific && player.playWhenReady && player.hasNextMediaItem() && consecutive < LIMIT
        val item = player.currentMediaItem
        Log.w(TAG, "曲 ${item?.mediaId} を再生できない（${error.errorCodeName}）: ${if (skip) "次の曲に進む" else "止める"}", error)
        report(PlaybackFailure(item?.mediaId, item?.mediaMetadata?.title?.toString().orEmpty(), reason, skipped = skip))
        if (skip) {
            player.seekToNextMediaItem()
            player.prepare()
        } else {
            consecutive = 0
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) consecutive = 0
    }

    companion object {
        private const val TAG = "FailedTrackSkipper"

        /** 続けてこの数の曲を再生できなければ、進まずに止まる */
        const val LIMIT = 5
    }
}
