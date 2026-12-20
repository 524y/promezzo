package app.promezzo.playback

import android.content.Context
import android.os.Handler
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource

/** 曲（ストリーム）が切り替わるたびに、その曲の mediaId とレンダラー時刻を [tracker] に知らせる音声レンダラー。 */
@UnstableApi
class TrackingAudioRenderer(
    context: Context,
    mediaCodecSelector: MediaCodecSelector,
    enableDecoderFallback: Boolean,
    eventHandler: Handler?,
    eventListener: AudioRendererEventListener?,
    audioSink: AudioSink,
    private val tracker: StreamTracker,
) : MediaCodecAudioRenderer(context, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink) {

    private val window = Timeline.Window()
    private val period = Timeline.Period()

    override fun onStreamChanged(
        formats: Array<out Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
        val mediaId = try {
            val timeline = timeline
            val windowIndex = timeline.getPeriodByUid(mediaPeriodId.periodUid, period).windowIndex
            timeline.getWindow(windowIndex, window).mediaItem.mediaId
        } catch (e: RuntimeException) {
            null
        }
        if (mediaId != null) tracker.onStreamChanged(startPositionUs, offsetUs, mediaId)
    }
}
