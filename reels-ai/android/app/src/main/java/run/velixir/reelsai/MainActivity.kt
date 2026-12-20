package run.velixir.reelsai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import run.velixir.reelsai.data.ReelItem
import run.velixir.reelsai.data.ReelQueue
import run.velixir.reelsai.data.ReelSettings
import run.velixir.reelsai.data.Store
import run.velixir.reelsai.service.AutomationState
import run.velixir.reelsai.ui.ReelsScreen

class MainActivity : ComponentActivity() {

    private var pendingOpen: String? = null

    private val picker = registerMediaPicker()

    private fun registerMediaPicker() = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        val added = uris.mapNotNull { uri ->
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val name = queryName(uri)
            val size = querySize(uri)
            ReelItem(uri = uri.toString(), name = name, caption = "")
        }
        val current = AutomationState.queue.value
        val existing = current.map { it.uri }.toSet()
        val merged = current + added.filter { it.uri !in existing }
        AutomationState.queue.value = merged
        Store.saveQueue(this, merged)
        AutomationState.addLog("${added.size} video(s) adicionados a fila")
    }

    private val notifPerm = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    private fun queryName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "video"
        }
        return uri.lastPathSegment ?: "video"
    }

    private fun querySize(uri: Uri): Long {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return 0L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AutomationState.queue.value = ReelQueue.recover(Store.loadQueue(this))
        Store.saveQueue(this, AutomationState.queue.value)
        AutomationState.settings.value = Store.loadSettings(this)
        handleIntent(intent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF7C3AED),
                    secondary = Color(0xFFE50914),
                    background = Color(0xFF0A0710),
                    surface = Color(0xFF15101F),
                ),
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ReelsScreen(
                        onPickVideos = { picker.launch(arrayOf("video/*")) },
                        onOpenAccessibility = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onOpenOverlay = {
                            startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:$packageName"),
                                ),
                            )
                        },
                        onOpenInstagram = {
                            packageManager.getLaunchIntentForPackage("com.instagram.android")?.let {
                                startActivity(it)
                            }
                        },
                        onSaveSettings = { s: ReelSettings ->
                            AutomationState.settings.value = s
                            Store.saveSettings(this, s)
                        },
                        onSaveQueue = { q: List<ReelItem> ->
                            AutomationState.queue.value = q
                            Store.saveQueue(this, q)
                        },
                        onStartOverlay = {
                            val i = Intent(this, run.velixir.reelsai.service.OverlayService::class.java)
                                .setAction(run.velixir.reelsai.service.OverlayService.ACTION_SHOW)
                            startForegroundService(i)
                        },
                        initialTab = pendingOpen,
                    )
                }
            }
        }
    }

    private fun handleIntent(i: Intent?) {
        pendingOpen = when {
            i?.getBooleanExtra("open_picker", false) == true -> "picker"
            i?.getBooleanExtra("open_queue", false) == true -> "queue"
            i?.getBooleanExtra("open_settings", false) == true -> "settings"
            i?.getBooleanExtra("open_history", false) == true -> "history"
            else -> null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }
}
