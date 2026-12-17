package run.velixir.socialbotpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import run.velixir.socialbotpro.AppViewModel
import run.velixir.socialbotpro.local.LocalBridge
import run.velixir.socialbotpro.local.LocalTask
import run.velixir.socialbotpro.local.LocalTaskStatus
import run.velixir.socialbotpro.local.LocalTaskType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val LBG = Color(0xFF0B0B0F)
private val LCARD = Color(0xFF15151C)
private val LMUTED = Color(0xFF9A9AA8)
private val LACCENT = Color(0xFFE1306C)
private val LOK = Color(0xFF7BE0A8)
private val LERR = Color(0xFFFF9A9A)
private val LWARN = Color(0xFFFFC46B)

/**
 * ── PAINEL DO MODO INSTAGRAM LOCAL ──────────────────────────────────────────
 *
 * Mostra, em tempo real:
 *  - se o Instagram oficial está instalado;
 *  - se o serviço de acessibilidade está ativo;
 *  - a tela reconhecida no Instagram;
 *  - as tarefas (com confirmação, cancelamento e exclusão);
 *  - o acompanhamento visual dos passos e o histórico de ações.
 */
@Composable
fun LocalInstagramScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val tasks by vm.localTasks.collectAsStateWithLifecycle()
    val logs by vm.localLogs.collectAsStateWithLifecycle()
    val running by vm.localRunning.collectAsStateWithLifecycle()
    val paused by vm.localPaused.collectAsStateWithLifecycle()
    val status by vm.localStatus.collectAsStateWithLifecycle()
    val stepLog by vm.localStepLog.collectAsStateWithLifecycle()
    val screen by vm.localScreen.collectAsStateWithLifecycle()
    val connected by vm.localAccessibilityConnected.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()

    var instagramInstalled by remember { mutableStateOf(LocalBridge.isInstagramInstalled(context)) }
    var accessibilityEnabled by remember { mutableStateOf(LocalBridge.isEnabledInSettings(context)) }

    // Revalida ao voltar para a tela (ex.: depois de ativar a acessibilidade).
    LaunchedEffect(Unit) {
        instagramInstalled = LocalBridge.isInstagramInstalled(context)
        accessibilityEnabled = LocalBridge.isEnabledInSettings(context)
    }

    var showForm by remember { mutableStateOf(false) }
    var showAccessibilityConsent by remember { mutableStateOf(false) }
    var type by remember { mutableStateOf(LocalTaskType.OPEN_HOME) }
    var target by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

    Column(
        Modifier.fillMaxSize().background(LBG).padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Instagram Local", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "Usa o Instagram já conectado no aparelho, sem Meta Developers, Facebook Login ou API da Meta.",
            color = LMUTED, fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))

        // ── Diagnóstico de pré-requisitos ──
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = LCARD),
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(Modifier.padding(12.dp)) {
                StatusRow("App oficial do Instagram", instagramInstalled, "Instalado", "Não instalado")
                StatusRow("Serviço de acessibilidade", accessibilityEnabled && connected, "Ativo", "Inativo")
                StatusRow("Tela reconhecida", screen.name != "DESCONHECIDA", screen.name, "Aguardando")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showAccessibilityConsent = true },
                        modifier = Modifier.weight(1f),
                    ) { Text("ATIVAR ACESSIBILIDADE", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = {
                            instagramInstalled = LocalBridge.isInstagramInstalled(context)
                            accessibilityEnabled = LocalBridge.isEnabledInSettings(context)
                            LocalBridge.openInstagram(context)
                        },
                        enabled = instagramInstalled,
                        modifier = Modifier.weight(1f),
                    ) { Text("ABRIR INSTAGRAM", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { LocalBridge.openAppDetailsSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("CONFIGURAÇÕES DO APP (SAMSUNG: CONFIGURAÇÕES RESTRITAS)", fontSize = 10.sp) }
                Spacer(Modifier.height(4.dp))
                Text(
                    "No Samsung/Android 13+, se o serviço não ligar: Configurações do app → menu ⋮ → " +
                        "\"Permitir configurações restritas\" → ative. Depois volte em Acessibilidade → " +
                        "\"MovieFlix Social Bot PRO\" → Ativar.",
                    color = LWARN, fontSize = 10.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "O Android não permite agir com o app em segundo plano: a execução só ocorre com o Instagram aberto na tela e o serviço ativo.",
                    color = Color(0xFF6E6E7A), fontSize = 10.sp,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // ── Controles de execução ──
        Text("Execução", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Text("Status: $status", color = LMUTED, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.startLocalRunner() },
                enabled = !running,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) { Text("INICIAR") }
            OutlinedButton(
                onClick = { if (paused) vm.resumeLocalRunner() else vm.pauseLocalRunner() },
                enabled = running,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) { Text(if (paused) "RETOMAR" else "PAUSAR") }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = { vm.stopLocalRunner() },
            enabled = running,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) { Text("INTERROMPER AGORA") }

        Spacer(Modifier.height(12.dp))

        // ── Nova tarefa ──
        Button(onClick = { showForm = !showForm }) { Text(if (showForm) "Fechar" else "NOVA TAREFA") }
        if (showForm) {
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LocalTaskType.values().toList()) { t ->
                    FilterChip(
                        selected = type == t,
                        onClick = { type = t },
                        label = { Text(t.label, fontSize = 10.sp) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            if (type != LocalTaskType.OPEN_HOME) {
                OutlinedTextField(
                    value = target,
                    onValueChange = { target = it },
                    label = { Text("Usuário do Instagram (sem @)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
            }
            if (type == LocalTaskType.SEND_DM || type == LocalTaskType.COMMENT) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Mensagem") },
                    modifier = Modifier.fillMaxWidth().height(110.dp),
                )
                Spacer(Modifier.height(6.dp))
            }
            Button(onClick = {
                vm.addLocalTask(type, target, text, requiresConfirmation = true)
                target = ""; text = ""; showForm = false
            }) { Text("Adicionar tarefa") }
            Spacer(Modifier.height(4.dp))
            Text(
                "Toda tarefa relevante exige sua confirmação antes de executar.",
                color = Color(0xFF6E6E7A), fontSize = 10.sp,
            )
        }

        if (message != null && messageTag == "local") {
            Spacer(Modifier.height(6.dp))
            Text(message!!, color = LOK, fontSize = 12.sp)
        }

        Spacer(Modifier.height(12.dp))

        // ── Painel de tarefas ──
        Text("Painel de tarefas (${tasks.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        if (tasks.isEmpty()) {
            Text("Nenhuma tarefa criada.", color = LMUTED, fontSize = 12.sp)
        }
        tasks.forEach { t ->
            LocalTaskCard(
                task = t,
                fmt = fmt,
                onConfirm = { vm.confirmLocalTask(t.id) },
                onCancel = { vm.cancelLocalTask(t.id) },
                onDelete = { vm.deleteLocalTask(t.id) },
            )
        }

        Spacer(Modifier.height(12.dp))

        // ── Acompanhamento visual ──
        Text("Acompanhamento visual", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        if (stepLog.isEmpty()) {
            Text("Sem passos registrados nesta execução.", color = LMUTED, fontSize = 11.sp)
        } else {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = LCARD),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    stepLog.takeLast(12).forEach { line ->
                        Text("• $line", color = LMUTED, fontSize = 11.sp)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // ── Histórico de ações ──
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Histórico de ações (${logs.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { vm.clearLocalLogs() }) { Text("Limpar", fontSize = 11.sp) }
        }
        if (logs.isEmpty()) {
            Text("Nenhuma ação registrada.", color = LMUTED, fontSize = 12.sp)
        }
        logs.take(30).forEach { l ->
            Card(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                colors = CardDefaults.cardColors(containerColor = LCARD),
                shape = RoundedCornerShape(10.dp),
            ) {
                Column(Modifier.padding(8.dp)) {
                    Text("${fmt.format(Date(l.timestamp))} · ${l.action} — ${l.result}", color = Color.White, fontSize = 11.sp)
                    if (!l.detail.isNullOrBlank()) Text(l.detail!!, color = LMUTED, fontSize = 10.sp)
                }
            }
        }
    }
    // ── Consentimento explícito antes de abrir as Configurações de Acessibilidade ──
    // O Google Play exige divulgação destacada e consentimento do usuário para
    // serviços de acessibilidade que não são ferramentas de acessibilidade.
    if (showAccessibilityConsent) {
        AlertDialog(
            onDismissRequest = { showAccessibilityConsent = false },
            containerColor = LCARD,
            title = { Text("Ativar o serviço de acessibilidade?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "O modo Instagram Local usa o serviço de acessibilidade do Android para:\n\n" +
                        "• ler apenas os textos visíveis na tela do Instagram oficial;\n" +
                        "• tocar em botões visíveis para executar as tarefas que você iniciar;\n" +
                        "• digitar mensagens que você mesmo escreveu.\n\n" +
                        "Ele NÃO lê senhas, cookies, tokens ou a sessão interna do Instagram, " +
                        "NÃO age em outros aplicativos e só funciona com o Instagram aberto na tela.\n\n" +
                        "A ativação é voluntária e pode ser desligada a qualquer momento em " +
                        "Configurações → Acessibilidade. Ao continuar, você será levado a essa tela " +
                        "para ativar o serviço manualmente.",
                    color = LMUTED, fontSize = 12.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAccessibilityConsent = false
                    LocalBridge.openAccessibilitySettings(context)
                }) { Text("Entendi, abrir Configurações") }
            },
            dismissButton = {
                TextButton(onClick = { showAccessibilityConsent = false }) { Text("Cancelar") }
            },
        )
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean, okText: String, badText: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            contentDescription = null,
            tint = if (ok) LOK else LWARN,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(if (ok) okText else badText, color = if (ok) LOK else LWARN, fontSize = 11.sp)
    }
}

@Composable
private fun LocalTaskCard(
    task: LocalTask,
    fmt: SimpleDateFormat,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val statusColor = when (task.status) {
        LocalTaskStatus.CONCLUIDA.name -> LOK
        LocalTaskStatus.FALHA.name -> LERR
        LocalTaskStatus.AGUARDANDO_CONFIRMACAO.name -> LWARN
        LocalTaskStatus.CANCELADA.name -> LMUTED
        else -> Color.White
    }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        colors = CardDefaults.cardColors(containerColor = LCARD),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        runCatching { LocalTaskType.valueOf(task.type).label }.getOrDefault(task.type),
                        color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    )
                    if (task.targetUsername.isNotBlank()) Text("@${task.targetUsername}", color = LMUTED, fontSize = 11.sp)
                    if (task.message.isNotBlank()) Text(task.message, color = LMUTED, fontSize = 11.sp, maxLines = 2)
                    Text("${fmt.format(Date(task.createdAt))} · ${task.status}", color = statusColor, fontSize = 10.sp)
                    if (!task.error.isNullOrBlank()) Text(task.error!!, color = LERR, fontSize = 10.sp)
                }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, null, tint = LMUTED) }
            }
            if (task.status == LocalTaskStatus.AGUARDANDO_CONFIRMACAO.name) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onConfirm) { Text("CONFIRMAR", fontSize = 11.sp) }
                    OutlinedButton(onClick = onCancel) { Text("CANCELAR", fontSize = 11.sp) }
                }
            } else if (task.status == LocalTaskStatus.PENDENTE.name) {
                TextButton(onClick = onCancel) { Text("Cancelar tarefa", fontSize = 11.sp) }
            }
        }
    }

}
