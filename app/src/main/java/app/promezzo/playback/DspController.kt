package app.promezzo.playback

import android.content.Context
import app.promezzo.dsp.AccentHandling
import app.promezzo.dsp.DspChain
import app.promezzo.dsp.GainMethod
import app.promezzo.dsp.Preset
import app.promezzo.dsp.ProcessingLevel
import app.promezzo.dsp.VolumeCeiling
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 音声処理の設定。 */
data class DspSettings(
    val preset: Preset = Preset.WALK,
    val enabled: Boolean = true,
    /** 事前解析で、短い強音の手前でどれだけ下げておくか */
    val accent: AccentHandling = AccentHandling.BALANCED,
    /** 音量上限の保護 */
    val ceiling: VolumeCeiling = VolumeCeiling.LOOSE,
    /** 事前解析で、各時点のゲインを決める方法 */
    val method: GainMethod = GainMethod.RANGE,
) {
    /** 処理の強さ 0〜4（[ProcessingLevel]） */
    val level: Int get() = ProcessingLevel.of(enabled, preset)

    /** 処理の強さを変えた設定。0 にしてもプリセットは残す。 */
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
    private const val KEY_ACCENT = "accent"
    private const val KEY_CEILING = "ceiling"
    private const val KEY_METHOD = "gain_method"

    val chain = DspChain()

    private val _settings = MutableStateFlow(DspSettings())
    val settings: StateFlow<DspSettings> = _settings.asStateFlow()

    private var initialized = false

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val preset = prefs.getString(KEY_PRESET, null)
            ?.let { name -> Preset.entries.find { it.name == name } }
            ?: Preset.WALK
        val accent = prefs.getString(KEY_ACCENT, null)
            ?.let { name -> AccentHandling.entries.find { it.name == name } }
            ?: AccentHandling.BALANCED
        val ceiling = prefs.getString(KEY_CEILING, null)
            ?.let { name -> VolumeCeiling.entries.find { it.name == name } }
            ?: VolumeCeiling.LOOSE
        val method = prefs.getString(KEY_METHOD, null)
            ?.let { name -> GainMethod.entries.find { it.name == name } }
            ?: GainMethod.RANGE
        apply(DspSettings(preset, prefs.getBoolean(KEY_ENABLED, true), accent, ceiling, method))
    }

    fun update(context: Context, settings: DspSettings) {
        apply(settings)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PRESET, settings.preset.name)
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_ACCENT, settings.accent.name)
            .putString(KEY_CEILING, settings.ceiling.name)
            .putString(KEY_METHOD, settings.method.name)
            .apply()
    }

    private fun apply(settings: DspSettings) {
        chain.preset = settings.preset
        chain.enabled = settings.enabled
        chain.volumeCeiling = settings.ceiling
        _settings.value = settings
    }
}
