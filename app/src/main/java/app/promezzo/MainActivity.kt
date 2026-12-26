package app.promezzo

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.promezzo.library.LibraryStore
import app.promezzo.playback.describeExtras
import app.promezzo.playback.voiceQueries
import app.promezzo.ui.PromezzoApp
import app.promezzo.ui.PromezzoTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PromezzoTheme {
                PromezzoApp(viewModel)
            }
        }
        // 画面の回転などで作り直したときは、同じ依頼を繰り返さない
        if (savedInstanceState == null) playFromSearch(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        playFromSearch(intent)
    }

    /** 音声アシスタントなどが、検索語での再生を画面に依頼したとき（MEDIA_PLAY_FROM_SEARCH）に再生する。 */
    private fun playFromSearch(intent: Intent) {
        if (intent.action != MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) return
        // 最近使ったアプリの一覧から開き直すと、前の依頼がもう一度届く
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val query = intent.getStringExtra(SearchManager.QUERY)
        Log.i(TAG, "画面への検索での再生の依頼：「$query」 ${describeExtras(intent.extras)}（$referrer）")
        viewModel.playFromSearch(voiceQueries(query, intent.extras))
    }

    /** 画面を表示するたびに、アプリを閉じている間に追加・削除された曲を一覧に反映する。 */
    override fun onStart() {
        super.onStart()
        if (LibraryStore.hasPermission(this)) viewModel.refreshLibrary()
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}
