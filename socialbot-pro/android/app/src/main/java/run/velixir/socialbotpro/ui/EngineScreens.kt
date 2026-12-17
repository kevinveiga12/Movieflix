package run.velixir.socialbotpro.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import org.json.JSONArray
import run.velixir.socialbotpro.AppViewModel
import run.velixir.socialbotpro.local.AutomationConfigEntity
import run.velixir.socialbotpro.local.AutomationEventEntity
import run.velixir.socialbotpro.local.AutomationProgressCalculator
import run.velixir.socialbotpro.local.AutomationReportBuilder
import run.velixir.socialbotpro.local.AutomationState
import run.velixir.socialbotpro.local.AutomationType
import run.velixir.socialbotpro.local.ItemStatus
import run.velixir.socialbotpro.local.LocalBridge
import run.velixir.socialbotpro.local.LocalTaskType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val EBG = Color(0xFF0B0B0F)
private val ECARD = Color(0xFF15151C)
private val EMUTED = Color(0xFF9A9AA8)
private val EACCENT = Color(0xFFE1306C)
private val EOK = Color(0xFF7BE0A8)
private val EERR = Color(0xFFFF9A9A)
private val EWARN = Color(0xFFFFC46B)

@Composable
private fun ETitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = EMUTED, fontSize = 12.sp)
    }
}

@Composable
private fun ECard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = ECARD),
        shape = RoundedCornerShape(14.dp),
    ) { Column(Modifier.padding(12.dp), content = content) }
}

@Composable
private fun EStat(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = ECARD),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(label, color = EMUTED, fontSize = 10.sp)
        }
    }
}

// ── 2. MEU INSTAGRAM ─────────────────────────────────────────────────────────

@Composable
fun MeuInstagramScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val profile by vm.localProfile.collectAsStateWithLifecycle()
    val connected by vm.localAccessibilityConnected.collectAsStateWithLifecycle()
    val screen by vm.localScreen.collectAsStateWithLifecycle()
    val snapshots by vm.localSnapshots.collectAsStateWithLifecycle()
    val followingSnaps by vm.localFollowingSnapshots.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    val igAccount by vm.igAccount.collectAsStateWithLifecycle()
    val igPosts by vm.igPosts.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

    var igInstalled by remember { mutableStateOf(LocalBridge.isInstagramInstalled(context)) }
    var accEnabled by remember { mutableStateOf(LocalBridge.isEnabledInSettings(context)) }
    LaunchedEffect(Unit) {
        igInstalled = LocalBridge.isInstagramInstalled(context)
        accEnabled = LocalBridge.isEnabledInSettings(context)
    }

    val followersList = remember(snapshots) {
        snapshots.firstOrNull()?.let { s ->
            runCatching { JSONArray(s.usernamesJson).let { a -> (0 until a.length()).map { a.getString(it) } } }
                .getOrDefault(emptyList())
        } ?: emptyList()
    }
    val followingList = remember(followingSnaps) {
        followingSnaps.firstOrNull()?.let { s ->
            runCatching { JSONArray(s.usernamesJson).let { a -> (0 until a.length()).map { a.getString(it) } } }
                .getOrDefault(emptyList())
        } ?: emptyList()
    }

    Column(Modifier.fillMaxSize().background(EBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ETitle("Meu Instagram", "Perfil real da conta conectada no app oficial")

        ECard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(64.dp).background(Color(0xFF23232E), RoundedCornerShape(32.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.AccountCircle, null, tint = EACCENT, modifier = Modifier.size(48.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        profile?.username?.let { "@$it" } ?: "Perfil não capturado",
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    )
                    if (!profile?.fullName.isNullOrBlank()) {
                        Text(profile!!.fullName!!, color = EMUTED, fontSize = 13.sp)
                    }
                    Text(
                        when {
                            !igInstalled -> "Instagram não instalado"
                            accEnabled && connected -> "Conectado · tela: ${screen.name}"
                            accEnabled -> "Acessibilidade ativada, aguardando conexão"
                            else -> "Acessibilidade desativada"
                        },
                        color = if (accEnabled && connected) EOK else EWARN, fontSize = 11.sp,
                    )
                }
            }
            if (!profile?.bio.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(profile!!.bio!!, color = Color(0xFFD0D0DA), fontSize = 12.sp)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EStat("Publicações", profile?.posts?.toString() ?: "—", Modifier.weight(1f))
                EStat("Seguidores", profile?.followers?.toString() ?: "—", Modifier.weight(1f))
                EStat("Seguindo", profile?.following?.toString() ?: "—", Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.captureLocalProfile() }, modifier = Modifier.weight(1f)) {
                    Text("ATUALIZAR PERFIL", fontSize = 11.sp)
                }
                OutlinedButton(onClick = { LocalBridge.openInstagram(context) }, modifier = Modifier.weight(1f)) {
                    Text("ABRIR INSTAGRAM", fontSize = 11.sp)
                }
            }
            if (profile != null) {
                Spacer(Modifier.height(4.dp))
                Text("Atualizado em ${fmt.format(Date(profile!!.updatedAt))}", color = EMUTED, fontSize = 10.sp)
            }
            if (message != null && messageTag == "local") {
                Spacer(Modifier.height(6.dp))
                Text(message!!, color = EOK, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        ECard {
            Text("Listas de seguidores e seguindo", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                "Abra a lista no Instagram e toque em capturar. Os dados vêm dos textos visíveis da tela.",
                color = EMUTED, fontSize = 11.sp,
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.captureFollowerSnapshot("followers") }, modifier = Modifier.weight(1f)) {
                    Text("CAPTURAR SEGUIDORES", fontSize = 10.sp)
                }
                OutlinedButton(onClick = { vm.captureFollowerSnapshot("following") }, modifier = Modifier.weight(1f)) {
                    Text("CAPTURAR SEGUINDO", fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("Seguidores capturados: ${followersList.size} · Seguindo: ${followingList.size}", color = EMUTED, fontSize = 11.sp)
            if (followersList.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(followersList.take(30).joinToString(", ") { "@$it" }, color = Color(0xFFD0D0DA), fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        ECard {
            Text("Publicações disponíveis", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (igPosts.isEmpty()) {
                Text(
                    "Nenhuma publicação carregada. Use a aba Publicações para atualizar pela integração oficial.",
                    color = EMUTED, fontSize = 11.sp,
                )
            } else {
                igPosts.take(10).forEach { p ->
                    Text(
                        "• ${p.caption?.take(60) ?: "(sem legenda)"} · ${p.likeCount ?: "—"} curtidas",
                        color = Color(0xFFD0D0DA), fontSize = 11.sp,
                    )
                }
            }
            if (igAccount != null) {
                Spacer(Modifier.height(4.dp))
                Text("Conta oficial: @${igAccount!!.username} · ${igAccount!!.tokenStatus}", color = EMUTED, fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "O app não pede senha do Instagram, não lê cookies/tokens internos e não contorna verificações. " +
                "Se um dado não estiver visível na tela, ele aparece como —.",
            color = Color(0xFF6E6E7A), fontSize = 11.sp,
        )
    }
}

// ── 7. MINHAS AUTOMAÇÕES ─────────────────────────────────────────────────────

@Composable
fun MinhasAutomacoesScreen(vm: AppViewModel) {
    val configs by vm.automationConfigs.collectAsStateWithLifecycle()
    val events by vm.automationEvents.collectAsStateWithLifecycle()
    val runningId by vm.engineRunningId.collectAsStateWithLifecycle()
    val engineState by vm.engineState.collectAsStateWithLifecycle()
    val engineStatus by vm.engineStatus.collectAsStateWithLifecycle()
    val stepLog by vm.engineStepLog.collectAsStateWithLifecycle()
    val currentItem by vm.engineCurrentItem.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

    var showForm by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(AutomationType.INTERACT) }
    var orderMode by remember { mutableStateOf("lista") }
    var maxItems by remember { mutableStateOf("20") }
    var interval by remember { mutableStateOf("15") }
    var maxHour by remember { mutableStateOf("20") }
    var maxDay by remember { mutableStateOf("60") }
    var stopOnError by remember { mutableStateOf(false) }
    var template by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var itemTarget by remember { mutableStateOf("") }
    var itemMessage by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(EBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ETitle("Minhas Automações", "Motor com estados, fila, monitoramento e recuperação")

        ECard {
            Text("Execução atual", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                "${engineState.name} · $engineStatus" + (currentItem?.let { " · @$it" } ?: ""),
                color = when (engineState) {
                    AutomationState.EXECUTANDO -> EOK
                    AutomationState.ERRO -> EERR
                    AutomationState.PAUSADA -> EWARN
                    else -> EMUTED
                },
                fontSize = 12.sp,
            )
            if (stepLog.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(stepLog.takeLast(4).joinToString("\n"), color = EMUTED, fontSize = 10.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(onClick = { showForm = !showForm }, modifier = Modifier.fillMaxWidth()) {
            Text(if (showForm) "Fechar formulário" else "NOVA AUTOMAÇÃO")
        }
        if (showForm) {
            Spacer(Modifier.height(6.dp))
            ECard {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AutomationType.values().toList()) { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label, fontSize = 10.sp) })
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = orderMode == "lista", onClick = { orderMode = "lista" }, label = { Text("Ordem da lista", fontSize = 10.sp) })
                    FilterChip(selected = orderMode == "aleatoria", onClick = { orderMode = "aleatoria" }, label = { Text("Aleatória", fontSize = 10.sp) })
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = maxItems, onValueChange = { maxItems = it.filter { c -> c.isDigit() } }, label = { Text("Máx. itens") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = interval, onValueChange = { interval = it.filter { c -> c.isDigit() } }, label = { Text("Intervalo (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = maxHour, onValueChange = { maxHour = it.filter { c -> c.isDigit() } }, label = { Text("Máx./hora") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = maxDay, onValueChange = { maxDay = it.filter { c -> c.isDigit() } }, label = { Text("Máx./dia") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = stopOnError, onCheckedChange = { stopOnError = it })
                    Text("Parar ao primeiro erro", color = EMUTED, fontSize = 12.sp)
                }
                OutlinedTextField(value = template, onValueChange = { template = it }, label = { Text("Mensagem padrão (opcional)") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Button(onClick = {
                    vm.createAutomation(
                        name = name, type = type, orderMode = orderMode,
                        maxItems = maxItems.toIntOrNull() ?: 20,
                        intervalSeconds = interval.toIntOrNull() ?: 15,
                        maxPerHour = maxHour.toIntOrNull() ?: 20,
                        maxPerDay = maxDay.toIntOrNull() ?: 60,
                        stopOnError = stopOnError, messageTemplate = template,
                    )
                    name = ""; template = ""; showForm = false
                }) { Text("Criar automação") }
            }
        }
        if (message != null && messageTag == "automations") {
            Spacer(Modifier.height(6.dp))
            Text(message!!, color = EOK, fontSize = 12.sp)
        }

        Spacer(Modifier.height(10.dp))
        if (configs.isEmpty()) {
            Text("Nenhuma automação criada. Toque em NOVA AUTOMAÇÃO.", color = EMUTED, fontSize = 12.sp)
        }
        configs.forEach { cfg ->
            val items by vm.automationItems(cfg.id).collectAsStateWithLifecycle()
            val progress = remember(items, cfg.state) {
                AutomationProgressCalculator.compute(
                    items.map {
                        run.velixir.socialbotpro.local.AutomationItem(
                            id = it.id, automationId = it.automationId, position = it.position,
                            targetUsername = it.targetUsername, contentRef = it.contentRef, message = it.message,
                            status = runCatching { ItemStatus.valueOf(it.status) }.getOrDefault(ItemStatus.PENDENTE),
                            result = it.result, error = it.error, attempts = it.attempts,
                            startedAt = it.startedAt, finishedAt = it.finishedAt,
                        )
                    },
                    runCatching { AutomationState.valueOf(cfg.state) }.getOrDefault(AutomationState.PARADA),
                )
            }
            val isRunning = runningId == cfg.id
            ECard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(cfg.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "${runCatching { AutomationType.valueOf(cfg.type).label }.getOrDefault(cfg.type)} · ${cfg.state}",
                            color = when (cfg.state) {
                                AutomationState.EXECUTANDO.name -> EOK
                                AutomationState.ERRO.name -> EERR
                                AutomationState.PAUSADA.name -> EWARN
                                else -> EMUTED
                            },
                            fontSize = 11.sp,
                        )
                    }
                    IconButton(onClick = { expandedId = if (expandedId == cfg.id) null else cfg.id }) {
                        Icon(Icons.Filled.ExpandMore, null, tint = EMUTED)
                    }
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progress.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = EACCENT,
                    trackColor = Color(0xFF23232E),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Concluídas: ${progress.done} · Falhas: ${progress.failed} · Pendentes: ${progress.pending} · ${progress.percent}%",
                    color = EMUTED, fontSize = 11.sp,
                )
                Text(progress.nextStep, color = Color(0xFFD0D0DA), fontSize = 11.sp)
                if (!cfg.lastError.isNullOrBlank()) {
                    Text("Último erro: ${cfg.lastError}", color = EERR, fontSize = 11.sp)
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { vm.startAutomation(cfg.id) },
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f),
                    ) { Text("INICIAR", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { if (engineState == AutomationState.PAUSADA) vm.resumeAutomation() else vm.pauseAutomation() },
                        enabled = isRunning,
                        modifier = Modifier.weight(1f),
                    ) { Text(if (engineState == AutomationState.PAUSADA) "RETOMAR" else "PAUSAR", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { vm.stopAutomation() },
                        enabled = isRunning,
                        modifier = Modifier.weight(1f),
                    ) { Text("PARAR", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { vm.duplicateAutomation(cfg) }) { Text("Duplicar", fontSize = 11.sp) }
                    TextButton(onClick = { vm.resetAutomationFailed(cfg.id) }) { Text("Reenfileirar falhas", fontSize = 11.sp) }
                    TextButton(onClick = { vm.deleteAutomationConfig(cfg.id) }) { Text("Excluir", fontSize = 11.sp, color = EERR) }
                }

                if (expandedId == cfg.id) {
                    Spacer(Modifier.height(6.dp))
                    Text("Fila (${items.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    items.take(50).forEach { it ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "@${it.targetUsername.ifBlank { "—" }} · ${it.status}" +
                                    (it.error?.let { e -> " · $e" } ?: ""),
                                color = when (it.status) {
                                    ItemStatus.FALHA.name -> EERR
                                    ItemStatus.CONCLUIDA.name -> EOK
                                    else -> Color(0xFFD0D0DA)
                                },
                                fontSize = 11.sp, modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { vm.removeAutomationItem(it.id) }) {
                                Icon(Icons.Filled.Close, null, tint = EMUTED, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(value = itemTarget, onValueChange = { itemTarget = it }, label = { Text("Usuário (sem @)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (cfg.type == AutomationType.MESSAGE.name || cfg.type == AutomationType.INTERACT.name) {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(value = itemMessage, onValueChange = { itemMessage = it }, label = { Text("Mensagem / comentário") }, modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            if (itemTarget.isNotBlank()) {
                                vm.addAutomationItem(cfg.id, itemTarget, "", itemMessage)
                                itemTarget = ""; itemMessage = ""
                            }
                        }) { Text("Adicionar item", fontSize = 11.sp) }
                        OutlinedButton(onClick = {
                            val users = vm.contacts.value.map { it.username }
                            if (users.isNotEmpty()) vm.addAutomationItemsBulk(cfg.id, users)
                        }) { Text("Importar contatos", fontSize = 11.sp) }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("Eventos recentes (${events.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (events.isEmpty()) Text("Nenhum evento registrado.", color = EMUTED, fontSize = 12.sp)
        events.take(30).forEach { e ->
            Text(
                "${fmt.format(Date(e.timestamp))} · ${e.automationName} · ${e.action} — ${e.result}" +
                    (e.detail?.let { " · $it" } ?: ""),
                color = if (e.result == "ERRO") EERR else EMUTED, fontSize = 11.sp,
            )
        }
    }
}

// ── 5. PUBLICAÇÕES ───────────────────────────────────────────────────────────

@Composable
fun PublicacoesScreen(vm: AppViewModel) {
    val igPosts by vm.igPosts.collectAsStateWithLifecycle()
    val igAccount by vm.igAccount.collectAsStateWithLifecycle()
    val remoteQueues by vm.remoteQueues.collectAsStateWithLifecycle()
    val busy by vm.igBusy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().background(EBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ETitle("Publicações", "Publicações reais da conta e fila de publicação oficial")
        ECard {
            Text("Conta oficial", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (igAccount == null) {
                Text("Nenhuma conta conectada via OAuth oficial.", color = EMUTED, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Button(onClick = { vm.startInstagramOAuth() }) { Text("CONECTAR INSTAGRAM") }
            } else {
                Text("@${igAccount!!.username} · ${igAccount!!.tokenStatus}", color = Color.White, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { vm.loadPosts() }, enabled = !busy) { Text(if (busy) "Atualizando…" else "ATUALIZAR PUBLICAÇÕES") }
                    OutlinedButton(onClick = { vm.syncInstagram() }, enabled = !busy) { Text("SINCRONIZAR PERFIL") }
                }
            }
            if (message != null && messageTag == "posts") {
                Spacer(Modifier.height(6.dp))
                Text(message!!, color = EOK, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Publicações (${igPosts.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (igPosts.isEmpty()) {
            Text("Nenhuma publicação carregada. A publicação só é exibida quando vem da API oficial.", color = EMUTED, fontSize = 12.sp)
        }
        igPosts.take(30).forEach { p ->
            ECard {
                Text(p.caption?.take(120) ?: "(sem legenda)", color = Color.White, fontSize = 12.sp)
                Text(
                    "${p.mediaType ?: "—"} · ${p.likeCount ?: "—"} curtidas · ${p.commentsCount ?: "—"} comentários",
                    color = EMUTED, fontSize = 11.sp,
                )
                if (!p.permalink.isNullOrBlank()) {
                    TextButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, p.permalink)
                        }
                        context.startActivity(Intent.createChooser(send, "Abrir publicação"))
                    }) { Text("Abrir no Instagram", fontSize = 11.sp) }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Fila de publicação (${remoteQueues.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (remoteQueues.isEmpty()) {
            Text("Nenhuma fila de publicação criada.", color = EMUTED, fontSize = 12.sp)
        }
        remoteQueues.take(20).forEach { q ->
            ECard {
                Text("${q.name} · ${q.status}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                val total = runCatching { JSONArray(q.itemsJson).length() }.getOrDefault(0)
                Text("${q.currentIndex}/$total itens", color = EMUTED, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "A publicação só é marcada como concluída quando a API oficial confirma. Nada é simulado.",
            color = Color(0xFF6E6E7A), fontSize = 11.sp,
        )
    }
}

// ── 8. HISTÓRICO ─────────────────────────────────────────────────────────────

@Composable
fun HistoricoScreen(vm: AppViewModel) {
    val events by vm.automationEvents.collectAsStateWithLifecycle()
    val logs by vm.localLogs.collectAsStateWithLifecycle()
    val tasks by vm.localTasks.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }
    var tab by remember { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().background(EBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ETitle("Histórico", "Registros reais de execução")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Eventos (${events.size})", fontSize = 11.sp) })
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Ações (${logs.size})", fontSize = 11.sp) })
            FilterChip(selected = tab == 2, onClick = { tab = 2 }, label = { Text("Tarefas (${tasks.size})", fontSize = 11.sp) })
        }
        Spacer(Modifier.height(8.dp))
        when (tab) {
            0 -> {
                if (events.isEmpty()) Text("Nenhum evento registrado.", color = EMUTED, fontSize = 12.sp)
                events.take(100).forEach { e ->
                    ECard {
                        Text("${e.automationName} · ${e.action} — ${e.result}", color = if (e.result == "ERRO") EERR else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (!e.detail.isNullOrBlank()) Text(e.detail!!, color = EMUTED, fontSize = 11.sp)
                        Text(
                            "${fmt.format(Date(e.timestamp))} · ${e.durationMs / 1000}s · recuperações: ${e.recoveryAttempts}",
                            color = EMUTED, fontSize = 10.sp,
                        )
                    }
                }
            }
            1 -> {
                if (logs.isEmpty()) Text("Nenhuma ação registrada.", color = EMUTED, fontSize = 12.sp)
                logs.take(100).forEach { l ->
                    Text(
                        "${fmt.format(Date(l.timestamp))} · ${l.action} — ${l.result}" + (l.detail?.let { " · $it" } ?: ""),
                        color = if (l.result == "ERRO") EERR else EMUTED, fontSize = 11.sp,
                    )
                }
            }
            else -> {
                if (tasks.isEmpty()) Text("Nenhuma tarefa registrada.", color = EMUTED, fontSize = 12.sp)
                tasks.take(100).forEach { t ->
                    ECard {
                        Text("${t.type} · ${t.status}", color = if (t.status == "FALHA") EERR else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (t.targetUsername.isNotBlank()) Text("@${t.targetUsername}", color = EMUTED, fontSize = 11.sp)
                        if (!t.error.isNullOrBlank()) Text(t.error!!, color = EERR, fontSize = 11.sp)
                        Text(fmt.format(Date(t.createdAt)), color = EMUTED, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

// ── 9. RELATÓRIOS ────────────────────────────────────────────────────────────

@Composable
fun RelatoriosScreen(vm: AppViewModel) {
    val events by vm.automationEvents.collectAsStateWithLifecycle()
    val logs by vm.localLogs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var period by remember { mutableStateOf(0) } // 0 dia, 1 semana
    val now = System.currentTimeMillis()
    val from = if (period == 0) now - 86_400_000L else now - 7 * 86_400_000L
    val rows = remember(events) {
        events.map {
            run.velixir.socialbotpro.local.AutomationEventRow(
                timestamp = it.timestamp, automationId = it.automationId,
                automationName = it.automationName, action = it.action, result = it.result,
                detail = it.detail, durationMs = it.durationMs, recoveryAttempts = it.recoveryAttempts,
            )
        }
    }
    val report = remember(rows, period) { AutomationReportBuilder.build(rows, from, now) }
    val logRows = remember(logs) { logs.map { run.velixir.socialbotpro.local.ReportCalculator.LogRow(it.timestamp, it.action, it.result) } }
    val logStats = remember(logRows, period) { run.velixir.socialbotpro.local.ReportCalculator.stats(logRows, from, now) }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

    Column(Modifier.fillMaxSize().background(EBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        ETitle("Relatórios", "Diário, semanal, por automação e erros")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = period == 0, onClick = { period = 0 }, label = { Text("Diário (24h)", fontSize = 11.sp) })
            FilterChip(selected = period == 1, onClick = { period = 1 }, label = { Text("Semanal (7 dias)", fontSize = 11.sp) })
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EStat("Execuções", report.total.toString(), Modifier.weight(1f))
            EStat("Sucessos", report.success.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EStat("Falhas", report.failures.toString(), Modifier.weight(1f))
            EStat("Taxa", "${report.successRate}%", Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EStat("Duração total", "${report.totalDurationMs / 1000}s", Modifier.weight(1f))
            EStat("Recuperações", report.totalRecoveries.toString(), Modifier.weight(1f))
        }

        Spacer(Modifier.height(8.dp))
        ECard {
            Text("Por automação", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (report.byAutomation.isEmpty()) Text("Nenhuma execução no período.", color = EMUTED, fontSize = 12.sp)
            report.byAutomation.forEach { (k, v) -> Text("$k: $v", color = EMUTED, fontSize = 12.sp) }
        }
        Spacer(Modifier.height(6.dp))
        ECard {
            Text("Por tipo de ação", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (report.byAction.isEmpty()) Text("Nenhuma ação no período.", color = EMUTED, fontSize = 12.sp)
            report.byAction.forEach { (k, v) -> Text("$k: $v", color = EMUTED, fontSize = 12.sp) }
        }
        Spacer(Modifier.height(6.dp))
        ECard {
            Text("Erros (${report.errors.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (report.errors.isEmpty()) Text("Nenhum erro no período.", color = EOK, fontSize = 12.sp)
            report.errors.take(30).forEach { e ->
                Text("${fmt.format(Date(e.timestamp))} · ${e.automationName} · ${e.action} · ${e.detail ?: "—"}", color = EERR, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(6.dp))
        ECard {
            Text("Ações locais (${logStats.total})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("Sucessos: ${logStats.success} · Falhas: ${logStats.failures} · Taxa: ${logStats.successRate}%", color = EMUTED, fontSize = 12.sp)
        }

        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            val text = AutomationReportBuilder.toText(
                report,
                "Relatório",
                if (period == 0) "últimas 24h" else "últimos 7 dias",
            )
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Relatório Social Bot PRO")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(send, "Exportar relatório"))
        }, modifier = Modifier.fillMaxWidth()) { Text("EXPORTAR / COMPARTILHAR RELATÓRIO") }
    }
}
