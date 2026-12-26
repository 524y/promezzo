package app.promezzo.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * 車（Android Auto）に接続しているか。
 *
 * androidx.car.app の `CarConnection` と同じ方法（Android Auto の ContentProvider に問い合わせ、変化はブロードキャストで受け取る）で
 * 調べる。`CarConnection` を使わないのは、1.8.0 が問い合わせの結果（Cursor）を閉じないため。閉じるまでは Android Auto のプロセスに
 * 依存した状態が続き、そのプロセスが終了すると、システムが promezzo も終了させる。ここでは依存しない方法（unstable）で
 * 問い合わせ、結果をすぐに閉じる。
 */
object CarConnection {
    private const val TAG = "CarConnection"
    private const val AUTHORITY = "androidx.car.app.connection"
    private const val ACTION_UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
    private const val COLUMN_STATE = "CarConnectionState"
    private const val NOT_CONNECTED = 0

    fun connected(context: Context): Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        // 知らせるのは Android Auto なので、ほかのアプリから受け取れるようにする。届いた内容は使わず、問い合わせ直す
        context.registerReceiver(receiver, IntentFilter(ACTION_UPDATED), Context.RECEIVER_EXPORTED)
        send(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }
        .conflate()
        .map { state(context) }
        .distinctUntilChanged()
        .onEach { Log.i(TAG, "車との接続：$it") }
        .map { it != NOT_CONNECTED }
        .flowOn(Dispatchers.IO)

    /** 接続の状態（0 は未接続、2 は Android Auto）。Android Auto がないか、問い合わせに失敗したら未接続とする。 */
    private fun state(context: Context): Int = try {
        context.contentResolver.acquireUnstableContentProviderClient(AUTHORITY)?.use { client ->
            client.query(Uri.parse("content://$AUTHORITY"), arrayOf(COLUMN_STATE), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(COLUMN_STATE)
                if (column >= 0 && cursor.moveToNext()) cursor.getInt(column) else null
            }
        } ?: NOT_CONNECTED
    } catch (e: Exception) {
        Log.w(TAG, "車との接続を調べられない", e)
        NOT_CONNECTED
    }
}
