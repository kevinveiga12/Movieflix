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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import run.velixir.shortauto.auth.GoogleAuth
import run.velixir.shortauto.ui.ShortsScreen
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * Activity unica: tela + retorno do OAuth 2.0 do Google.
 *
 * OAuth usa o fluxo oficial de app nativo com PKCE e redirect loopback
 * (http://127.0.0.1:<porta>/oauth2redirect), aceito pelo Google para o
 * tipo de credencial "Aplicativo para computador" (Desktop app). Assim o
 * login funciona de verdade no Android sem depender de SHA-1 cadastrado.
 */
class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    private var pendingState: String? = null
    private var pendingVerifier: String? = null
    private var pendingRedirect: String? = null
    private var loopback: ServerSocket? = null

    private val browserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // O retorno chega pelo servidor loopback local.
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
    }

    override fun onDestroy() {
        closeLoopback()
        super.onDestroy()
    }

    private fun closeLoopback() {
        try { loopback?.close() } catch (_: Exception) {}
        loopback = null
    }

    private fun startOAuth() {
        val clientId = GoogleAuth.clientId(vm.settings.value.googleClientId)
        if (clientId.isBlank()) {
            vm.onLoginError(
                "Client ID do Google nao configurado. Abra Configuracoes e cole o Client ID " +
                    "(tipo Aplicativo para computador) do seu projeto no Google Cloud.",
            )
            return
        }
        closeLoopback()
        val state = GoogleAuth.newState()
        val verifier = GoogleAuth.newCodeVerifier()
        pendingState = state
        pendingVerifier = verifier

        lifecycleScope.launch {
            try {
                val server = withContext(Dispatchers.IO) {
                    ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
                }
                loopback = server
                val port = server.localPort
                val redirect = "http://127.0.0.1:$port/oauth2redirect"
                pendingRedirect = redirect

                // Aguarda o retorno do Google em segundo plano.
                launch(Dispatchers.IO) {
                    try {
                        val socket: Socket = server.accept()
                        socket.use { s ->
                            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                            val requestLine = reader.readLine().orEmpty()
                            val path = requestLine.split(" ").getOrNull(1).orEmpty()
                            val query = path.substringAfter("?", "")
                            val params = parseQuery(query)
                            val html = "<html><body style='background:#0B0B0F;color:#fff;font-family:sans-serif;" +
                                "text-align:center;padding-top:80px'><h2>VYBE / Shorts Auto</h2>" +
                                "<p>Autorizacao recebida. Voce pode fechar esta aba e voltar ao aplicativo.</p></body></html>"
                            val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                                "Content-Length: ${html.toByteArray().size}\r\nConnection: close\r\n\r\n$html"
                            s.getOutputStream().write(resp.toByteArray())
                            s.getOutputStream().flush()
                            runOnUiThread { handleOAuthParams(params) }
                        }
                    } catch (_: Exception) {
                        // servidor fechado/cancelado
                    }
                }

                val url = GoogleAuth.authorizeUrl(clientId, state, GoogleAuth.codeChallenge(verifier), redirect)
                browserLauncher.launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (e: Exception) {
                pendingState = null
                pendingVerifier = null
                closeLoopback()
                vm.onLoginError("Nao foi possivel iniciar o login: ${e.message}")
            }
        }
    }

    private fun parseQuery(q: String): Map<String, String> {
        if (q.isBlank()) return emptyMap()
        return q.split("&").mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else
                URLDecoder.decode(part.substring(0, i), "UTF-8") to
                    URLDecoder.decode(part.substring(i + 1), "UTF-8")
        }.toMap()
    }

    private fun handleOAuthParams(params: Map<String, String>) {
        val error = params["error"]
        if (!error.isNullOrBlank()) {
            pendingState = null
            pendingVerifier = null
            closeLoopback()
            vm.onLoginError(params["error_description"] ?: "O Google recusou a autorizacao ($error).")
            return
        }
        val code = params["code"]
        val returnedState = params["state"]
        val expected = pendingState
        val verifier = pendingVerifier
        val redirect = pendingRedirect
        if (code.isNullOrBlank() || expected == null || returnedState != expected || verifier == null || redirect == null) {
            pendingState = null
            pendingVerifier = null
            closeLoopback()
            vm.onLoginError("Resposta do Google invalida ou expirada. Toque em Conectar YouTube de novo.")
            return
        }
        pendingState = null
        pendingVerifier = null
        closeLoopback()

        val clientId = GoogleAuth.clientId(vm.settings.value.googleClientId)
        lifecycleScope.launch {
            try {
                val session = GoogleAuth.exchangeCode(clientId, code, verifier, redirect)
                vm.onLoggedIn(session)
            } catch (e: Exception) {
                vm.onLoginError(e.message ?: "Falha ao concluir o login.")
            }
        }
    }
}
