package run.velixir.shortsuploader

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import run.velixir.shortsuploader.ui.UploaderScreen
import run.velixir.shortsuploader.web.WebActivity

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFE50914),
                    secondary = Color(0xFFFF6B6B),
                    background = Color(0xFF0B0B0F),
                    surface = Color(0xFF15151C),
                ),
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    UploaderScreen(
                        vm = vm,
                        onLogin = {
                            startActivity(
                                Intent(this, WebActivity::class.java).apply {
                                    putExtra(WebActivity.EXTRA_MODE, WebActivity.MODE_LOGIN)
                                },
                            )
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshLoginState()
    }
}
