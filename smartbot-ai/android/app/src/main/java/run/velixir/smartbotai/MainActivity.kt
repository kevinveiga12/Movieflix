package run.velixir.smartbotai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import run.velixir.smartbotai.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF22D3EE),
                    secondary = Color(0xFF8B5CF6),
                    tertiary = Color(0xFFF472B6),
                    background = Color(0xFF070A12),
                    surface = Color(0xFF101624),
                    surfaceVariant = Color(0xFF182033),
                    onBackground = Color(0xFFE6EDF7),
                    onSurface = Color(0xFFE6EDF7),
                ),
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    AppRoot(vm)
                }
            }
        }
    }
}
