package app.promezzo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.promezzo.library.LibraryStore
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
    }

    /** 画面を表示するたびに、アプリを閉じている間に追加・削除された曲を一覧に反映する。 */
    override fun onStart() {
        super.onStart()
        if (LibraryStore.hasPermission(this)) viewModel.refreshLibrary()
    }
}
