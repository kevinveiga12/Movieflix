package run.velixir.igpublisher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import run.velixir.igpublisher.auth.InstagramAuth
import run.velixir.igpublisher.ui.PublisherScreen

/**
 * ── ACTIVITY ÚNICA ───────────────────────────────────────────────────────────
 *
 * Duas responsabilidades além de desenhar a tela:
 *
 *   1. abrir a tela de autorização do Meta no navegador;
 *   2. capturar o retorno do OAuth (`run.velixir.igpublisher://oauth?code=...`)
 *      e trocar o `code` por uma sessão.
 *
 * O retorno chega por `onNewIntent` porque a Activity já está viva quando o
 * navegador devolve o controle — o Android não recria o app, ele entrega o
 * Intent à instância existente.
 */
class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private val browserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // O resultado do navegador não traz o code: ele volta pelo deep link.
            // Nada a fazer aqui — o onNewIntent trata.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFE1306C),
                    secondary = Color(0xFFF58529),
                    background = Color(0xFF0B0B0F),
                    surface = Color(0xFF15151C),
                ),
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    PublisherScreen(
                        vm = vm,
                        onLogin = { startOAuth() },
                    )
                }
            }
        }

        // Se o app foi aberto PELO retorno do OAuth (processo morto), trata aqui.
        handleOAuthIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun startOAuth() {
        if (!InstagramAuth.isConfigured()) {
            vm.onLoggedInError(
                "App ID do Meta não configurado. Compile com -PmetaAppId=<seu App ID>. " +
                    "O guia está em instagram-publisher/README.md.",
            )
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(InstagramAuth.authorizeUrl()))
        browserLauncher.launch(intent)
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "run.velixir.igpublisher" || data.host != "oauth") return

        val code = data.getQueryParameter("code")
        val error = data.getQueryParameter("error_description") ?: data.getQueryParameter("error")
        if (code.isNullOrBlank()) {
            vm.onLoggedInError(error ?: "O Instagram não devolveu o código de autorização.")
            return
        }

        lifecycleScope.launch {
            try {
                val session = InstagramAuth.exchangeCode(this@MainActivity, code)
                vm.onLoggedIn(session)
            } catch (e: Exception) {
                vm.onLoggedInError(e.message ?: "Falha ao concluir o login.")
            }
        }
    }
}
