package app.promezzo.playback

import android.content.Context
import android.os.Handler
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.promezzo.dsp.FloatProcessor

/**
 * 音声の出力先を [ProcessingAudioSink]（float で処理してから float で出力する）にし、
 * 音声レンダラーを [TrackingAudioRenderer]（再生中の曲と位置を知らせる）にする RenderersFactory。
 */
@UnstableApi
class ProcessingRenderersFactory(
    context: Context,
    private val processor: FloatProcessor,
) : DefaultRenderersFactory(context) {

    private val tracker = StreamTracker()

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        out.add(
            TrackingAudioRenderer(
                context, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink, tracker,
            ),
        )
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(true)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
        return ProcessingAudioSink(sink, processor, tracker)
    }
}
