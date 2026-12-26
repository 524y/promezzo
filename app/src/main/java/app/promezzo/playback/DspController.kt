package app.promezzo.playback

import android.content.Context
import app.promezzo.dsp.DspChain
import app.promezzo.dsp.Preset
import app.promezzo.dsp.ProcessingLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 音声処理の設定。 */
data class DspSettings(
    val preset: Preset = Preset.LOW,
    val enabled: Boolean = true,
) {
    /** 処理の強さの段階（[ProcessingLevel]） */
    val level: Int get() = ProcessingLevel.of(enabled, preset)

    /** 処理の強さを変えた設定。OFF にしてもプリセットは残す。 */
    fun withLevel(level: Int): DspSettings {
        val preset = ProcessingLevel.presetOf(level) ?: return copy(enabled = false)
        return copy(enabled = true, preset = preset)
    }
}

/**
 * 再生サービスと画面が共有する音声処理の窓口（同じプロセス内で動くため、シングルトンで共有する）。
 *
 * 設定は SharedPreferences に保存し、次回の起動時にも引き継ぐ。
 */
object DspController {

    private const val PREFS = "dsp"
    private const val KEY_PRESET = "preset"
    private const val KEY_ENABLED = "enabled"

    val chain = DspChain()

    private val _settings = MutableStateFlow(DspSettings())
    val settings: StateFlow<DspSettings> = _settings.asStateFlow()

    private var initialized = false

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val preset = Preset.fromStoredName(prefs.getString(KEY_PRESET, null))
        apply(DspSettings(preset, prefs.getBoolean(KEY_ENABLED, true)))
    }

    fun update(context: Context, settings: DspSettings) {
        apply(settings)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PRESET, settings.preset.name)
            .putBoolean(KEY_ENABLED, settings.enabled)
            .apply()
    }

    private fun apply(settings: DspSettings) {
        chain.enabled = settings.enabled
        _settings.value = settings
    }
}
