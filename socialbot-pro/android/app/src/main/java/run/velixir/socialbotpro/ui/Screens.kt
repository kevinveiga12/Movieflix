package run.velixir.socialbotpro.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import run.velixir.socialbotpro.AppViewModel
import run.velixir.socialbotpro.data.Automation
import run.velixir.socialbotpro.data.Contact
import run.velixir.socialbotpro.data.MessageTemplate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BG = Color(0xFF0B0B0F)
private val CARD = Color(0xFF15151C)
private val MUTED = Color(0xFF9A9AA8)
private val ACCENT = Color(0xFFE1306C)

@Composable
private fun ScreenTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(bottom = 12.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = MUTED, fontSize = 12.sp)
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = CARD),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(value, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(label, color = MUTED, fontSize = 11.sp)
        }
    }
}

@Composable
fun DashboardScreen(vm: AppViewModel) {
    val contacts by vm.contactCount.collectAsStateWithLifecycle()
    val active by vm.activeAutomations.collectAsStateWithLifecycle()
    val pending by vm.pendingSchedules.collectAsStateWithLifecycle()
    val success by vm.successCount.collectAsStateWithLifecycle()
    val errors by vm.errorCount.collectAsStateWithLifecycle()
    val igAccount by vm.igAccount.collectAsStateWithLifecycle()
    val remoteHistory by vm.remoteHistory.collectAsStateWithLifecycle()
    val running by vm.running.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()

    val localProfile by vm.localProfile.collectAsStateWithLifecycle()
    val automationConfigs by vm.automationConfigs.collectAsStateWithLifecycle()
    val engineState by vm.engineState.collectAsStateWithLifecycle()
    val engineStatus by vm.engineStatus.collectAsStateWithLifecycle()
    val engineRunningId by vm.engineRunningId.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().background(BG).padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        ScreenTitle("Início", "MovieFlix Social Bot PRO")

        // ── Cartão do perfil (dados reais capturados da tela) ──
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = CARD),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(48.dp).background(Color(0xFF23232E), RoundedCornerShape(24.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.AccountCircle, null, tint = ACCENT, modifier = Modifier.size(36.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            localProfile?.username?.let { "@$it" } ?: "Meu Instagram",
                            color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (localProfile == null) "Toque em Meu Instagram para capturar o perfil"
                            else "${localProfile!!.followers ?: "—"} seguidores · ${localProfile!!.following ?: "—"} seguindo · ${localProfile!!.posts ?: "—"} posts",
                            color = MUTED, fontSize = 11.sp,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Automações: ${automationConfigs.size} · Motor: ${engineState.name}" +
                        (engineRunningId?.let { " · #$it" } ?: "") + " · $engineStatus",
                    color = if (engineState.name == "EXECUTANDO") Color(0xFF7BE0A8) else MUTED,
                    fontSize = 11.sp,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // ── Cartão do Instagram Local ──
        val context = LocalContext.current
        var igInstalled by remember { mutableStateOf(run.velixir.socialbotpro.local.LocalBridge.isInstagramInstalled(context)) }
        var accEnabled by remember { mutableStateOf(run.velixir.socialbotpro.local.LocalBridge.isEnabledInSettings(context)) }
        val accConnected by vm.localAccessibilityConnected.collectAsStateWithLifecycle()
        val localScreen by vm.localScreen.collectAsStateWithLifecycle()
        LaunchedEffect(Unit) {
            igInstalled = run.velixir.socialbotpro.local.LocalBridge.isInstagramInstalled(context)
            accEnabled = run.velixir.socialbotpro.local.LocalBridge.isEnabledInSettings(context)
        }
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = CARD),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("Instagram Local", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        !igInstalled -> "O app oficial do Instagram não está instalado neste aparelho."
                        accEnabled && accConnected -> "Serviço de acessibilidade ativo · tela: ${localScreen.name}"
                        accEnabled -> "Serviço ativado nas configurações, aguardando conexão do Android."
                        else -> "Ative o serviço de acessibilidade na aba Local para começar."
                    },
                    color = if (accEnabled && accConnected) Color(0xFF7BE0A8) else MUTED,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Usa a conta já conectada no app oficial do Instagram. Sem OAuth, sem senha, sem servidor.",
                    color = Color(0xFF6E6E7A), fontSize = 11.sp,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        val stateLabel = if (paused) "PAUSADO" else if (running) "EXECUTANDO" else "PARADO"
        val detail = status.trim()
        Text(
            if (detail.isEmpty() || detail.equals(stateLabel, ignoreCase = true)) "Automações: $stateLabel"
            else "Automações: $stateLabel · $detail",
            color = MUTED, fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Seguidores importados", contacts.toString(), Modifier.weight(1f))
            StatCard("Automações ativas", active.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Tarefas concluídas", success.toString(), Modifier.weight(1f))
            StatCard("Erros", errors.toString(), Modifier.weight(1f))
        }

        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.startBot() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("INICIAR") }
            OutlinedButton(onClick = { vm.pauseBot() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("PAUSAR") }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.resumeBot() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("RETOMAR") }
            OutlinedButton(onClick = { vm.stopBot() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) { Text("ENCERRAR") }
        }

        if (message != null && messageTag == "dashboard") {
            Spacer(Modifier.height(12.dp))
            Text(message!!, color = Color(0xFF7BE0A8), fontSize = 12.sp)
        }

        Spacer(Modifier.height(16.dp))
        Text("Histórico recente", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        if (remoteHistory.isEmpty()) {
            Text("Nenhuma operação registrada ainda.", color = MUTED, fontSize = 12.sp)
        } else {
            remoteHistory.take(5).forEach { h ->
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    colors = CardDefaults.cardColors(containerColor = CARD),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Text("${h.operation} — ${h.result}", color = Color.White, fontSize = 12.sp)
                        Text(h.timestamp, color = MUTED, fontSize = 10.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Os números acima vêm do banco local do aparelho. Nada é simulado: as tarefas locais só rodam com o Instagram aberto e o serviço de acessibilidade ativo.",
            color = Color(0xFF6E6E7A),
            fontSize = 11.sp,
        )
    }
}

@Composable
fun AccountsScreen(vm: AppViewModel) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(BG).padding(16.dp)) {
        ScreenTitle("Contas", "Conexão oficial com o Instagram")
        Text(
            "A conexão com o Instagram é independente do login do app e usa o OAuth oficial da Meta. " +
                "O app não pede senha do Instagram e não cria aplicativo na Meta Developers.",
            color = MUTED, fontSize = 12.sp,
        )
        Spacer(Modifier.height(12.dp))
        if (accounts.isEmpty()) {
            Text("Nenhuma conta conectada ainda.", color = MUTED)
        } else {
            LazyColumn {
                items(accounts) { a ->
                    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = CARD)) {
                        Column(Modifier.padding(12.dp)) {
                            Text("@${a.username}", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("IG User ID: ${a.igUserId}", color = MUTED, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FollowersScreen(vm: AppViewModel) {
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf("Todas") }
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFollowers(uri, uri.lastPathSegment ?: "importacao")
    }

    val categories = listOf("Todas", "Novo contato", "Interessado", "Conversando", "Cliente", "Não interessado", "Não contatar")
    val filtered = contacts.filter {
        (categoryFilter == "Todas" || it.category == categoryFilter) &&
            (query.isBlank() || it.username.contains(query, ignoreCase = true))
    }

    Column(Modifier.fillMaxSize().background(BG).padding(16.dp)) {
        ScreenTitle("Seguidores", "${contacts.size} contatos importados")
        Button(onClick = { picker.launch(arrayOf("text/*", "application/json", "*/*")) }) {
            Icon(Icons.Filled.Upload, null); Spacer(Modifier.width(6.dp)); Text("Importar TXT / CSV / JSON")
        }
        if (message != null && messageTag == "followers") {
            Text(message!!, color = Color(0xFF7BE0A8), fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Pesquisar usuário") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        LazyRowChips(categories, categoryFilter) { categoryFilter = it }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(filtered, key = { it.id }) { c ->
                ContactRow(c) { updated -> vm.updateContact(updated) }
            }
        }
    }
}

@Composable
private fun LazyRowChips(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(options) { opt ->
            FilterChip(selected = opt == selected, onClick = { onSelect(opt) }, label = { Text(opt, fontSize = 11.sp) })
        }
    }
}

@Composable
internal fun ContactRow(contact: Contact, onUpdate: (Contact) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val categories = listOf("Novo contato", "Interessado", "Conversando", "Cliente", "Não interessado", "Não contatar")
    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp), colors = CardDefaults.cardColors(containerColor = CARD)) {
        Column(Modifier.padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("@${contact.username}", color = Color.White, fontSize = 14.sp)
                    Text(contact.category + if (contact.doNotContact) " · não contatar" else "", color = MUTED, fontSize = 11.sp)
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Opções", tint = MUTED)
                }
            }
            if (expanded) {
                LazyRowChips(categories, contact.category) { onUpdate(contact.copy(category = it, updatedAt = System.currentTimeMillis())) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = contact.doNotContact, onCheckedChange = { onUpdate(contact.copy(doNotContact = it)) })
                    Text("Não contatar", color = MUTED, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun MessagesScreen(vm: AppViewModel) {
    val templates by vm.templates.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var body by remember {
        mutableStateOf("🎬 Já conhece o MovieFlix? Temos filmes e séries para você aproveitar! 🍿 Acesse: https://movieflix.velixir.run/")
    }
    Column(Modifier.fillMaxSize().background(BG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ScreenTitle("Mensagens", "Modelos e central de mensagens")
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome do modelo") }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Mensagem") }, modifier = Modifier.fillMaxWidth().height(140.dp))
        Spacer(Modifier.height(8.dp))
        Button(onClick = { if (name.isNotBlank() && body.isNotBlank()) { vm.saveTemplate(name, body); name = "" } }) {
            Text("Salvar modelo")
        }
        Spacer(Modifier.height(14.dp))
        templates.forEach { t ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = CARD)) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(t.name, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.deleteTemplate(t.id) }) { Icon(Icons.Filled.Delete, null, tint = MUTED) }
                    }
                    Text(t.body, color = MUTED, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun AutomationsScreen(vm: AppViewModel) {
    val automations by vm.automations.collectAsStateWithLifecycle()
    var showForm by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("auto_reply") }
    var interval by remember { mutableStateOf("60") }
    var start by remember { mutableStateOf("08:00") }
    var end by remember { mutableStateOf("22:00") }
    var maxTasks by remember { mutableStateOf("20") }

    Column(Modifier.fillMaxSize().background(BG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ScreenTitle("Automações", "Somente recursos permitidos pela API oficial")
        Text(
            "Respostas automáticas a mensagens recebidas, boas-vindas autorizadas e respostas elegíveis a comentários. " +
                "Não há curtidas artificiais, seguidores automáticos nem disparos indiscriminados.",
            color = MUTED, fontSize = 11.sp,
        )
        Spacer(Modifier.height(10.dp))
        Button(onClick = { showForm = !showForm }) { Text(if (showForm) "Fechar" else "Nova automação") }
        if (showForm) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("auto_reply" to "Resposta", "welcome" to "Boas-vindas", "comment_reply" to "Comentário").forEach { (k, label) ->
                    FilterChip(selected = type == k, onClick = { type = k }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = interval, onValueChange = { interval = it }, label = { Text("Intervalo (s)") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = maxTasks, onValueChange = { maxTasks = it }, label = { Text("Limite") }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Início") }, modifier = Modifier.weight(1f))
                OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("Fim") }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (name.isNotBlank()) {
                    vm.saveAutomation(
                        Automation(
                            name = name, type = type,
                            intervalSeconds = interval.toIntOrNull() ?: 60,
                            startTime = start, endTime = end,
                            maxTasks = maxTasks.toIntOrNull() ?: 20,
                        ),
                    )
                    name = ""; showForm = false
                }
            }) { Text("Salvar automação") }
        }
        Spacer(Modifier.height(12.dp))
        automations.forEach { a ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = CARD)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("${a.type} · a cada ${a.intervalSeconds}s · ${a.startTime}–${a.endTime} · máx ${a.maxTasks}", color = MUTED, fontSize = 11.sp)
                    }
                    Switch(checked = a.enabled, onCheckedChange = { vm.toggleAutomation(a) })
                    IconButton(onClick = { vm.deleteAutomation(a.id) }) { Icon(Icons.Filled.Delete, null, tint = MUTED) }
                }
            }
        }
    }
}

@Composable
fun SchedulesScreen(vm: AppViewModel) {
    val schedules by vm.schedules.collectAsStateWithLifecycle()
    val automations by vm.automations.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")) }
    Column(Modifier.fillMaxSize().background(BG).padding(16.dp)) {
        ScreenTitle("Agendamentos", "${schedules.size} agendados")
        if (automations.isEmpty()) {
            Text("Crie uma automação antes de agendar.", color = MUTED)
        } else {
            Button(onClick = {
                vm.addSchedule(automations.first().id, System.currentTimeMillis() + 60 * 60 * 1000)
            }) { Text("Agendar próxima automação (+1h)") }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn {
            items(schedules, key = { it.id }) { s ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp), colors = CardDefaults.cardColors(containerColor = CARD)) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fmt.format(Date(s.runAt)), color = Color.White)
                            Text("Automação #${s.automationId} · ${s.status}", color = MUTED, fontSize = 11.sp)
                        }
                        IconButton(onClick = { vm.deleteSchedule(s.id) }) { Icon(Icons.Filled.Delete, null, tint = MUTED) }
                    }
                }
            }
        }
    }
}

@Composable
fun HistoryScreen(vm: AppViewModel) {
    val history by vm.history.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }
    Column(Modifier.fillMaxSize().background(BG).padding(16.dp)) {
        ScreenTitle("Histórico", "${history.size} registros")
        LazyColumn(Modifier.weight(1f)) {
            items(history, key = { it.id }) { h ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp), colors = CardDefaults.cardColors(containerColor = CARD)) {
                    Column(Modifier.padding(10.dp)) {
                        Text("${fmt.format(Date(h.timestamp))} · @${h.account}", color = Color.White, fontSize = 12.sp)
                        Text("${h.activity} — ${h.result}", color = if (h.result == "ERRO") Color(0xFFFF9A9A) else MUTED, fontSize = 11.sp)
                        if (h.error != null) Text(h.error, color = Color(0xFFFF9A9A), fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun NotificationsScreen(vm: AppViewModel) {
    val notifications by vm.notifications.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(BG).padding(16.dp)) {
        ScreenTitle("Notificações", "${notifications.size} avisos")
        if (notifications.isEmpty()) Text("Nenhuma notificação.", color = MUTED)
        LazyColumn {
            items(notifications, key = { it.id }) { n ->
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp), colors = CardDefaults.cardColors(containerColor = CARD)) {
                    Column(Modifier.padding(10.dp)) {
                        Text(n.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(n.body, color = MUTED, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var notifGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifGranted = granted
    }

    Column(Modifier.fillMaxSize().background(BG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ScreenTitle("Configurações", "Conta e permissões")
        Text("Usuário: ${user?.username ?: "—"}", color = Color.White)
        Text("Versão: ${run.velixir.socialbotpro.BuildConfig.VERSION_NAME}", color = MUTED, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        if (!notifGranted) {
            Button(onClick = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("Permitir notificações")
            }
            Spacer(Modifier.height(10.dp))
        }
        OutlinedButton(onClick = { vm.logout() }) { Text("Sair da conta") }
        Spacer(Modifier.height(16.dp))
        Text(
            "O app executa em segundo plano com serviço em primeiro plano e notificação persistente. " +
                "Se o usuário forçar a parada nas configurações do Android, o sistema pode impedir a execução até uma nova abertura.",
            color = Color(0xFF6E6E7A), fontSize = 11.sp,
        )
    }
}
