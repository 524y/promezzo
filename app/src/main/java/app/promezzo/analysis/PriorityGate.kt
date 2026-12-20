package app.promezzo.analysis

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * 再生する曲の解析（優先）と、充電中のライブラリ解析（後回し）の調整。
 *
 * 優先の解析が待っている間と実行中は、後回しの解析は [awaitLowAllowed] で一時停止する。
 * 後回しの解析を中断すると先頭からやり直しになるので、キャンセルせずに止めておき、優先の解析が終わったら続きから再開する。
 */
class PriorityGate {

    /** 待っている、または実行中の優先の解析の数 */
    private val highCount = MutableStateFlow(0)

    val isHighActive: Boolean get() = highCount.value > 0

    /** 優先の解析として [block] を実行する。待っている間（ロックの待ちなど）も含めて [block] に入れる。 */
    suspend fun <R> high(block: suspend () -> R): R {
        highCount.update { it + 1 }
        try {
            return block()
        } finally {
            highCount.update { it - 1 }
        }
    }

    /** 後回しの解析が、処理の区切りごとに呼ぶ。優先の解析があれば、なくなるまで待つ。待ったら true。 */
    suspend fun awaitLowAllowed(): Boolean {
        if (highCount.value == 0) return false
        highCount.first { it == 0 }
        return true
    }
}
