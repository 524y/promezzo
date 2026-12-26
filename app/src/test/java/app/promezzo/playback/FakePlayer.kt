package app.promezzo.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import java.lang.reflect.Proxy

/**
 * テスト用の Player。playWhenReady、再生の状態、キュー、metadata、listener への知らせだけを、ExoPlayer と同じように動かす。
 * 使っていないメソッドは、0、false、null を返す。
 */
class FakePlayer(var items: List<MediaItem>) {

    var playWhenReady = false
        private set
    var state = Player.STATE_READY
    var index = 0
        private set
    var prepareCount = 0
        private set

    /** 音声フォーカスを取得しているか。ExoPlayer と同じく、STATE_IDLE 以外で再生したときに取得し、一時停止では手放さない */
    var hasAudioFocus = false

    var metadata: MediaMetadata = MediaMetadata.EMPTY
        set(value) {
            field = value
            notify { it.onMediaMetadataChanged(value) }
        }

    private val listeners = ArrayList<Player.Listener>()

    val player: Player = Proxy.newProxyInstance(
        javaClass.classLoader,
        arrayOf(Player::class.java),
    ) { proxy, method, args ->
        when (method.name) {
            "addListener" -> { listeners += args[0] as Player.Listener; null }
            "removeListener" -> { listeners -= args[0] as Player.Listener; null }
            "getPlayWhenReady" -> playWhenReady
            "getPlaybackState" -> state
            "play" -> {
                if (state != Player.STATE_IDLE) hasAudioFocus = true
                setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                null
            }
            "pause" -> { setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST); null }
            "prepare" -> { prepareCount++; state = Player.STATE_BUFFERING; null }
            "getMediaMetadata" -> metadata
            "getMediaItemCount" -> items.size
            "getCurrentMediaItem" -> items.getOrNull(index)
            "getCurrentMediaItemIndex" -> index
            "hasNextMediaItem" -> index + 1 < items.size
            "seekToNextMediaItem" -> { if (index + 1 < items.size) index++; null }
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args[0]
            "toString" -> "FakePlayer"
            else -> when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                Float::class.javaPrimitiveType -> 0f
                else -> null
            }
        }
    } as Player

    /** ExoPlayer と同じく、値が同じでも理由が変われば listener に知らせる。 */
    fun setPlayWhenReady(value: Boolean, reason: Int) {
        playWhenReady = value
        notify { it.onPlayWhenReadyChanged(value, reason) }
    }

    fun notify(event: (Player.Listener) -> Unit) = listeners.toList().forEach(event)

    companion object {
        fun item(id: String): MediaItem = MediaItem.Builder().setMediaId(id).build()
    }
}
