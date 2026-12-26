package app.promezzo.library

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 読み込んだライブラリ。画面と再生サービスが同じプロセスで動くので、分類した結果を共有する。
 */
object LibraryStore {
    private val _library = MutableStateFlow<Library?>(null)

    /** 最後に読み込んだライブラリ。まだ読み込んでいなければ null */
    val library: StateFlow<Library?> = _library.asStateFlow()

    private val mutex = Mutex()

    /** MediaStore を読み直す。前回から曲の追加、削除、変更がなく、画面の言語も同じなら、前回と同じオブジェクトを返す。 */
    suspend fun refresh(context: Context): Library = mutex.withLock { load(context) }

    /** 読み込み済みのライブラリ。まだなら読み込む。 */
    suspend fun get(context: Context): Library = mutex.withLock { _library.value ?: load(context) }

    private suspend fun load(context: Context): Library =
        Library.load(context, _library.value).also { _library.value = it }

    /** 曲を読み込む権限があるか。ないときは、読み込んでも空のライブラリになる。 */
    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
}
