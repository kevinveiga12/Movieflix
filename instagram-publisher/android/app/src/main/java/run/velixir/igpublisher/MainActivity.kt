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
 * ── ACTIVITY ÚNICA ──────────────────────────────────────────────────────────
 *
 * Três responsabilidades além de desenhar a tela:
 *
 *   1. buscar a configuração do Meta no SERVIDOR (não no binário);
 *   2. abrir a tela de autorização do Meta no navegador, com `state` aleatório;
 *   3. capturar o retorno do OAuth e mandar o `code` ao servidor para troca.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE O `state` IMPORTA
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A versão anterior mandava `state=igpublisher` — um literal fixo. Isso não
 * protege contra CSRF: qualquer site poderia montar a mesma URL de autorização e
 * induzir a pessoa a autorizar um app diferente, e o retorno seria aceito porque
 * o valor "batia" (era sempre o mesmo).
 *
 * Agora cada tentativa gera 32 bytes aleatórios, guardados em memória até o
 * retorno. Se o `state` que volta não for idêntico ao que saiu, o `code` é
 * descartado sem ser trocado. Um `code` não trocado é inútil.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE O RETORNO CHEGA EM `onNewIntent`
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * Quando o navegador devolve o controle, a Activity já está viva — o Android não
 * recria o app, entrega o Intent à instância existente. `onCreate` cobre o caso
 * oposto: o sistema matou o processo enquanto o navegador estava aberto, e o app
 * é recriado já com o Intent de retorno.
 */
class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    /**
     * `state` da tentativa de login em andamento.
     *
     * Fica em memória (não em disco) de propósito: se o processo morrer, o
     * `state` se perde e o retorno é recusado — o que é o comportamento correto,
     * porque não há como provar que aquele retorno pertence a esta tentativa.
     */
    private var pendingState: String? = null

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

    /**
     * Abre a autorização do Meta.
     *
     * A configuração vem do servidor. Se ainda não chegou (rede lenta), busca
     * agora em vez de recusar — o botão não deve falhar por uma corrida de
     * inicialização.
     */
    private fun startOAuth() {
        val config = vm.config.value
        if (config == null) {
            lifecycleScope.launch {
                try {
                    val fetched = InstagramAuth.fetchConfig()
                    if (!fetched.configured) {
                        vm.onLoggedInError(
                            "O MovieFlix ainda não tem o App ID do Meta configurado. " +
                                "Um administrador precisa preenchê-lo em Admin → Aplicativos.",
                        )
                        return@launch
                    }
                    launchBrowser(fetched)
                } catch (e: Exception) {
                    vm.onLoggedInError(
                        e.message ?: "Não foi possível carregar a configuração do Instagram.",
                    )
                }
            }
            return
        }

        if (!config.configured) {
            vm.onLoggedInError(
                "O MovieFlix ainda não tem o App ID do Meta configurado. " +
                    "Um administrador precisa preenchê-lo em Admin → Aplicativos.",
            )
            return
        }
        launchBrowser(config)
    }

    private fun launchBrowser(config: run.velixir.igpublisher.auth.RemoteConfig) {
        val state = InstagramAuth.newState()
        pendingState = state
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(InstagramAuth.authorizeUrl(config, state)))
            browserLauncher.launch(intent)
        } catch (e: Exception) {
            pendingState = null
            vm.onLoggedInError(
                "Não foi possível abrir o navegador para o login: ${e.message}",
            )
        }
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "run.velixir.igpublisher" || data.host != "oauth") return

        /*
          ── O RETORNO AGORA TRAZ UM TICKET, NÃO UM `code` ─────────────────────
          O callback HTTPS do servidor já trocou o `code` por token e guardou a
          sessão sob um ticket de uso único. O deep link carrega só o ticket —
          nunca o token, que iria para o histórico do navegador e para o log do
          sistema. Ver `server/routes/instagram.js` → callbackPage().
        */
        val ticket = data.getQueryParameter("ticket")
        val returnedState = data.getQueryParameter("state")
        val error = data.getQueryParameter("error_description") ?: data.getQueryParameter("error")

        if (ticket.isNullOrBlank()) {
            pendingState = null
            vm.onLoggedInError(
                error ?: "O Instagram não devolveu o retorno de autorização. Tente conectar de novo.",
            )
            return
        }

        /*
          ── VALIDAÇÃO DO `state` ──────────────────────────────────────────────
          Se o valor não bater, o retorno não pertence a esta tentativa. O ticket
          é descartado sem ser enviado ao servidor — e, mesmo que fosse, o
          servidor recusaria porque o `state` faz parte do resgate.
        */
        val expected = pendingState
        if (expected == null || returnedState != expected) {
            pendingState = null
            vm.onLoggedInError(
                "A resposta do Instagram não corresponde a esta tentativa de login. " +
                    "Por segurança, o acesso foi recusado. Toque em \"Conectar Instagram\" de novo.",
            )
            return
        }
        pendingState = null

        lifecycleScope.launch {
            try {
                val session = InstagramAuth.claimSession(ticket, expected)
                vm.onLoggedIn(session)
            } catch (e: Exception) {
                vm.onLoggedInError(e.message ?: "Falha ao concluir o login.")
            }
        }
    }
}