package app.promezzo.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.promezzo.dsp.FloatProcessor

/** 音声の出力先を [ProcessingAudioSink]（float で処理してから float で出力する）にする RenderersFactory。 */
@UnstableApi
class ProcessingRenderersFactory(
    context: Context,
    private val processor: FloatProcessor,
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(true)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
        return ProcessingAudioSink(sink, processor)
    }
}
