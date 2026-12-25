package app.promezzo.queue

import android.content.Context

/**
 * 次回の起動時に戻す再生キュー。再生サービスが記録し（[QueueRecorder]）、画面が起動時に戻す。
 * その前にイヤホンのボタンなどで再生の操作が届いたときは、再生サービスが戻す。
 * SharedPreferences に保存する。メインスレッドから使う。
 */
object QueueStore {
    private const val PREFS = "queue"
    private const val KEY = "queue"

    private lateinit var appContext: Context
    private var last: String? = null

    @Synchronized
    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        last = prefs().getString(KEY, null)
    }

    fun load(): SavedQueue? = last?.let(SavedQueue::decode)

    fun save(queue: SavedQueue) {
        val text = queue.encode()
        if (text == last) return
        last = text
        prefs().edit().putString(KEY, text).apply()
    }

    fun clear() {
        if (last == null) return
        last = null
        prefs().edit().remove(KEY).apply()
    }

    private fun prefs() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
