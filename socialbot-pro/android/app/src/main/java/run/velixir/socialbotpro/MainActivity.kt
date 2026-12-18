package run.velixir.socialbotpro

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import run.velixir.socialbotpro.ui.AppRoot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject
import run.velixir.socialbotpro.data.SocialBotApi

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleOAuthIntent(intent)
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
                    AppRoot(vm)
                }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == run.velixir.socialbotpro.v3.InstagramWebViewManager.FILE_CHOOSER_REQUEST) {
            val uris: Array<android.net.Uri>? = when {
                data?.clipData != null -> {
                    val c = data.clipData!!
                    Array(c.itemCount) { i -> c.getItemAt(i).uri }
                }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
            run.velixir.socialbotpro.v3.InstagramWebViewManager.onFileChooserResult(uris)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    /**
     * Ao voltar do navegador (OAuth) ou de outra tela, reconsulta a conta no
     * backend para refletir o estado real (conectada / expirada / desconectada).
     */
    override fun onResume() {
        super.onResume()
        vm.onReturnedToApp()
        vm.refreshAccount()
    }

    /**
     * Retorno do OAuth oficial: run.velixir.socialbotpro://oauth?ticket=…&state=…
     * Troca o ticket de uso único pela sessão no backend e salva a conta.
     */
    private fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "run.velixir.socialbotpro" || data.host != "oauth") return
        // A Meta pode devolver error=access_denied quando o usuário cancela.
        val oauthError = data.getQueryParameter("error")
        if (!oauthError.isNullOrBlank()) {
            val msg = if (oauthError == "access_denied") {
                "A autorização do Instagram foi cancelada. Toque em Tentar novamente para conectar."
            } else {
                "O Instagram recusou a autorização ($oauthError). Verifique a configuração do app Meta e tente novamente."
            }
            runOnUiThread { vm.reportOAuthError(msg) }
            return
        }
        val ticket = data.getQueryParameter("ticket") ?: return
        val state = data.getQueryParameter("state") ?: return
        // O state precisa ser o mesmo que este app gerou ao abrir o login.
        if (!run.velixir.socialbotpro.auth.SocialBotAuth.consumePendingOAuthState(this, state)) {
            runOnUiThread { vm.reportOAuthError("Retorno de autorização inválido. Tente conectar novamente.") }
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val session = run.velixir.socialbotpro.data.SocialBotMetaApi.claimOAuth(
                    this@MainActivity, ticket, state,
                )
                run.velixir.socialbotpro.data.SocialBotMetaApi.connectAccount(this@MainActivity, session)
                runOnUiThread {
                    vm.clearOAuthError()
                    vm.refreshAccount()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    vm.reportOAuthError(
                        "Não foi possível concluir a conexão com o Instagram: ${e.message ?: "erro desconhecido"}",
                    )
                }
            }
        }
    }
}
