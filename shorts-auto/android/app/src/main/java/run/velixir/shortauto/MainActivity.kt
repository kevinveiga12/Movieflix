package run.velixir.shortauto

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
import run.velixir.shortauto.auth.GoogleAuth
import run.velixir.shortauto.ui.ShortsScreen

/**
 * Activity unica: tela + retorno do OAuth 2.0 do Google (PKCE).
 */
class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private var pendingState: String? = null
    private var pendingVerifier: String? = null

    private val browserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // O retorno chega pelo deep link (onNewIntent).
        }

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
                    ShortsScreen(vm = vm, onLogin = { startOAuth() })
                }
            }
        }

        handleOAuthIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun startOAuth() {
        val clientId = GoogleAuth.clientId(vm.settings.value.googleClientId)
        if (clientId.isBlank()) {
            vm.onLoginError(
                "Client ID do Google nao configurado. Abra Configuracoes e cole o Client ID " +
                    "(tipo Android) do seu projeto no Google Cloud.",
            )
            return
        }
        val state = GoogleAuth.newState()
        val verifier = GoogleAuth.newCodeVerifier()
        pendingState = state
        pendingVerifier = verifier
        try {
            val url = GoogleAuth.authorizeUrl(clientId, state, GoogleAuth.codeChallenge(verifier))
            browserLauncher.launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            pendingState = null
            pendingVerifier = null
            vm.onLoginError("Nao foi possivel abrir o navegador: ${e.message}")
        }
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "run.velixir.shortauto" || data.host != "oauth2redirect") return

        val error = data.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            pendingState = null
            pendingVerifier = null
            vm.onLoginError(
                data.getQueryParameter("error_description") ?: "O Google recusou a autorizacao ($error).",
            )
            return
        }

        val code = data.getQueryParameter("code")
        val returnedState = data.getQueryParameter("state")
        val expected = pendingState
        val verifier = pendingVerifier

        if (code.isNullOrBlank() || expected == null || returnedState != expected || verifier == null) {
            pendingState = null
            pendingVerifier = null
            vm.onLoginError("Resposta do Google invalida ou expirada. Toque em Conectar YouTube de novo.")
            return
        }
        pendingState = null
        pendingVerifier = null

        val clientId = GoogleAuth.clientId(vm.settings.value.googleClientId)
        lifecycleScope.launch {
            try {
                val session = GoogleAuth.exchangeCode(clientId, code, verifier)
                vm.onLoggedIn(session)
            } catch (e: Exception) {
                vm.onLoginError(e.message ?: "Falha ao concluir o login.")
            }
        }
    }
}
