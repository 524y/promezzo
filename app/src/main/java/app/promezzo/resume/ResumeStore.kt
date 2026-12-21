package app.promezzo.resume

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 作品の演奏（[app.promezzo.library.Performance.id]）ごとの、続きから再生する位置。
 * 再生サービスが記録し、画面が表示する（同じプロセス内で動くため、シングルトンで共有する）。
 * SharedPreferences に保存し、次回の起動にも引き継ぐ。メインスレッドから使う。
 */
object ResumeStore {
    private const val PREFS = "resume"

    private lateinit var appContext: Context

    private val _points = MutableStateFlow<Map<String, ResumePoint>>(emptyMap())
    val points: StateFlow<Map<String, ResumePoint>> = _points.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _points.value = prefs.all.mapNotNull { (key, value) ->
            (value as? String)?.let(ResumeRules::decode)?.let { key to it }
        }.toMap()
    }

    fun save(workId: String, point: ResumePoint) {
        if (_points.value[workId] == point) return
        val before = _points.value
        val after = ResumeRules.trim(before + (workId to point))
        _points.value = after
        prefs().edit().apply {
            (before.keys - after.keys).forEach { remove(it) }
            putString(workId, ResumeRules.encode(point))
        }.apply()
    }

    fun remove(workId: String) {
        if (workId !in _points.value) return
        _points.value = _points.value - workId
        prefs().edit().remove(workId).apply()
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
