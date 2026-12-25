package app.promezzo.playback

import androidx.media3.common.PlaybackException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 曲を再生できない理由。
 *
 * @property fileSpecific その曲だけの問題か。false なら、次の曲に進んでも同じ問題が起きる
 */
enum class FailureReason(val text: String, val fileSpecific: Boolean) {
    FILE_NOT_FOUND("ファイルが見つかりません", true),
    NO_PERMISSION("ファイルを読み込む権限がありません", false),
    UNREADABLE("ファイルを読み込めません", true),
    UNSUPPORTED("対応していない形式か、ファイルが壊れています", true),
    OTHER("再生中に問題が起きました", false);

    companion object {
        /** @param errorCode [PlaybackException.errorCode]。1000 ごとに種類が分かれている */
        fun of(errorCode: Int): FailureReason = when (errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> FILE_NOT_FOUND
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> NO_PERMISSION
            // 端末のデコーダーがほかの用途に回されたもので、曲の問題ではない
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> OTHER
            in 2000..2999 -> UNREADABLE
            in 3000..4999 -> UNSUPPORTED
            else -> OTHER
        }
    }
}

/**
 * 再生できなかった曲の知らせ。
 *
 * @param mediaId 最後に失敗した曲
 * @param count 前の知らせを閉じてから失敗した曲の数
 * @param skipped 次の曲に進んだか。false なら再生を止めた
 */
data class PlaybackFailure(
    val mediaId: String?,
    val title: String,
    val reason: FailureReason,
    val skipped: Boolean,
    val count: Int = 1,
) {

    val message: String
        get() {
            val tracks = if (count == 1) "「$title」" else "「$title」など $count 曲"
            val result = if (skipped) "を再生できないため、次の曲に進みました" else "を再生できません"
            return "$tracks$result（${reason.text}）"
        }
}

/**
 * 再生サービスが記録し、画面が表示する、再生できなかった曲の知らせ（同じプロセスで動くため、シングルトンで共有する）。
 * 画面を表示していない間に起きたことも、次に画面を開いたときに知らせる。
 */
object PlaybackFailures {

    private val _latest = MutableStateFlow<PlaybackFailure?>(null)
    val latest: StateFlow<PlaybackFailure?> = _latest.asStateFlow()

    fun report(failure: PlaybackFailure) {
        val previous = _latest.value
        val count = when {
            previous == null -> 1
            // 同じ曲をもう一度再生しようとして失敗した
            previous.mediaId == failure.mediaId -> previous.count
            else -> previous.count + 1
        }
        _latest.value = failure.copy(count = count)
    }

    /** ユーザーが [failure] の知らせを閉じた。その間に別の知らせに変わっていたら、残す。 */
    fun dismiss(failure: PlaybackFailure) {
        _latest.compareAndSet(failure, null)
    }
}
