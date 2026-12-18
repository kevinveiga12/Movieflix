package run.velixir.socialbotpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.json.JSONObject
import run.velixir.socialbotpro.AppViewModel
import run.velixir.socialbotpro.data.SocialBotMetaApi

private val MBG = Color(0xFF0B0B0F)
private val MCARD = Color(0xFF15151C)
private val MMUTED = Color(0xFF9A9AA8)
private val MACCENT = Color(0xFFE1306C)
private val MOK = Color(0xFF7BE0A8)
private val MERR = Color(0xFFFF9A9A)

/**
 * Tela de diagnóstico da integração oficial Meta / Instagram do Social Bot PRO.
 * Mostra o estado real da configuração, da conta, das permissões e do webhook.
 * Nunca exibe tokens ou segredos.
 */
@Composable
fun MetaIntegrationScreen(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val account by vm.igAccount.collectAsStateWithLifecycle()
    val oauthError by vm.oauthError.collectAsStateWithLifecycle()
    val oauthInProgress by vm.oauthInProgress.collectAsStateWithLifecycle()
    var diagnostics by remember { mutableStateOf<JSONObject?>(null) }
    var permissions by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            busy = true
            error = null
            try {
                diagnostics = SocialBotMetaApi.diagnostics(context)
                if (account != null) {
                    permissions = try { SocialBotMetaApi.getPermissions(context) } catch (_: Exception) { null }
                }
            } catch (e: Exception) {
                error = e.message ?: "Falha ao consultar diagnóstico."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(
        Modifier.fillMaxSize().background(MBG).padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Integração Meta / Instagram", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("OAuth oficial exclusivo do Social Bot PRO", color = MMUTED, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))

        if (oauthError != null) {
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1418)),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("Conexão com o Instagram", color = MERR, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(oauthError!!, color = Color(0xFFE8C9CC), fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.retryInstagramOAuth() }, enabled = !oauthInProgress) {
                            Text(if (oauthInProgress) "Abrindo…" else "Tentar novamente")
                        }
                        TextButton(onClick = { vm.clearOAuthError() }) { Text("Fechar") }
                    }
                }
            }
        }

        Card(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            colors = CardDefaults.cardColors(containerColor = MCARD),
            shape = RoundedCornerShape(12.dp),
        ) {
            Column(Modifier.padding(12.dp)) {
                Text("Conta", color = Color.White, fontWeight = FontWeight.SemiBold)
                if (account == null) {
                    Text("Não conectada.", color = MMUTED, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { vm.startInstagramOAuth() }, enabled = !oauthInProgress) {
                        Text(if (oauthInProgress) "Abrindo…" else "CONECTAR INSTAGRAM")
                    }
                } else {
                    val a = account!!
                    Text("@${a.username}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("IG User ID: ${a.igUserId}", color = MMUTED, fontSize = 11.sp)
                    Text(
                        "Estado: ${if (a.tokenStatus == "expired") "SESSÃO EXPIRADA" else "CONECTADA"}",
                        color = if (a.tokenStatus == "expired") MERR else MOK,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.startInstagramOAuth() }, enabled = !oauthInProgress) { Text("RECONECTAR") }
                        OutlinedButton(onClick = { vm.disconnectInstagram() }) { Text("DESCONECTAR") }
                    }
                }
            }
        }

        val d = diagnostics
        if (d != null) {
            val cfg = d.optJSONObject("config")
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MCARD),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("Configuração", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("App ID: ${cfg?.optString("appId") ?: "—"}", color = MMUTED, fontSize = 12.sp)
                    Text("Modo: ${cfg?.optString("mode") ?: "—"}", color = MMUTED, fontSize = 12.sp)
                    Text("Modalidade: ${cfg?.optString("authMode") ?: "—"}", color = MMUTED, fontSize = 12.sp)
                    Text("Callback: ${cfg?.optString("redirectUri") ?: "—"}", color = MMUTED, fontSize = 11.sp)
                    Text("Webhook: ${cfg?.optString("webhookUrl") ?: "—"}", color = MMUTED, fontSize = 11.sp)
                    Text(
                        "App Secret no servidor: ${if (cfg?.optBoolean("hasAppSecret") == true) "sim" else "NÃO"}",
                        color = if (cfg?.optBoolean("hasAppSecret") == true) MOK else MERR,
                        fontSize = 12.sp,
                    )
                    Text(
                        "Verify Token: ${if (cfg?.optBoolean("hasWebhookVerifyToken") == true) "configurado" else "ausente"}",
                        color = if (cfg?.optBoolean("hasWebhookVerifyToken") == true) MOK else MERR,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        val p = permissions
        if (p != null) {
            val granted = p.optJSONArray("granted")
            val declined = p.optJSONArray("declined")
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MCARD),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("Permissões", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Concedidas: " + (0 until (granted?.length() ?: 0)).joinToString(", ") { granted!!.optString(it) }.ifBlank { "—" },
                        color = MOK, fontSize = 11.sp,
                    )
                    Text(
                        "Ausentes: " + (0 until (declined?.length() ?: 0)).joinToString(", ") { declined!!.optString(it) }.ifBlank { "—" },
                        color = MERR, fontSize = 11.sp,
                    )
                }
            }
        }

        if (error != null) {
            Text(error!!, color = MERR, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { load() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Atualizando…" else "ATUALIZAR DIAGNÓSTICO")
        }
    }
}
