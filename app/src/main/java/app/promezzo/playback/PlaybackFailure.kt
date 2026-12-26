package app.promezzo.playback

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import app.promezzo.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 曲を再生できない理由。
 *
 * @property fileSpecific その曲だけの問題か。false なら、次の曲に進んでも同じ問題が起きる
 */
enum class FailureReason(@param:StringRes val text: Int, val fileSpecific: Boolean) {
    FILE_NOT_FOUND(R.string.failure_file_not_found, true),
    NO_PERMISSION(R.string.failure_no_permission, false),
    UNREADABLE(R.string.failure_unreadable, true),
    UNSUPPORTED(R.string.failure_unsupported, true),
    OTHER(R.string.failure_other, false);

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

    fun message(resources: Resources): String {
        val reason = resources.getString(reason.text)
        return if (count == 1) {
            resources.getString(if (skipped) R.string.failure_one_skipped else R.string.failure_one, title, reason)
        } else {
            resources.getString(if (skipped) R.string.failure_many_skipped else R.string.failure_many, title, count, reason)
        }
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
