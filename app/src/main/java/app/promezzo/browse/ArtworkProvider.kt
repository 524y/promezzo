package app.promezzo.browse

import android.Manifest
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import app.promezzo.library.AlbumArtLoader
import app.promezzo.library.Track
import java.io.FileNotFoundException
import java.io.IOException

/**
 * 車の画面の一覧に出すアルバムアートを渡す、読み取り専用の ContentProvider。
 *
 * Android Auto は画像を content:// の URI でしか受け取らない。MediaStore の URI は、読み込む側のアプリに権限がないと開けないので、
 * promezzo が読んだ画像を渡す。ほかのアプリから権限なしに画像を読めないよう、相手を確かめる（[checkCaller]）。
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        checkCaller()
        val ids = uri.pathSegments.map { it.toLongOrNull() }
        val albumId = ids.getOrNull(0)
        val trackId = ids.getOrNull(1)
        if (mode != "r" || ids.size != 2 || albumId == null || trackId == null) throw FileNotFoundException(uri.toString())
        val trackUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, trackId)
        val bitmap = AlbumArtLoader.load(requireContext(), albumId, trackUri.toString(), SIZE_PX)
            ?: throw FileNotFoundException(uri.toString())
        return openPipeHelper(uri, MIME_TYPE, null, bitmap) { output, _, _, _, image ->
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(output).use { image?.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            } catch (e: IOException) {
                // 一覧を閉じたときなど、相手が読み終わる前に閉じた
            }
        }
    }

    /** promezzo 自身、Android Auto、端末の曲を読む権限のあるアプリにだけ渡す。 */
    private fun checkCaller() {
        if (Binder.getCallingUid() == Process.myUid() || callingPackage == ANDROID_AUTO) return
        val permission = requireContext().checkCallingPermission(Manifest.permission.READ_MEDIA_AUDIO)
        if (permission == PackageManager.PERMISSION_GRANTED) return
        Log.w(TAG, "アルバムアートを読む権限がない：$callingPackage")
        throw SecurityException("READ_MEDIA_AUDIO が必要")
    }

    override fun getType(uri: Uri): String = MIME_TYPE

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val TAG = "ArtworkProvider"
        private const val AUTHORITY = "app.promezzo.artwork"
        private const val MIME_TYPE = "image/jpeg"
        private const val SIZE_PX = 320
        private const val ANDROID_AUTO = "com.google.android.projection.gearhead"

        /** [track] のアルバムアートの URI。 */
        fun uriOf(track: Track): Uri = Uri.Builder()
            .scheme(ContentResolver.SCHEME_CONTENT)
            .authority(AUTHORITY)
            .appendPath(track.albumId.toString())
            .appendPath(track.id.toString())
            .build()
    }
}
