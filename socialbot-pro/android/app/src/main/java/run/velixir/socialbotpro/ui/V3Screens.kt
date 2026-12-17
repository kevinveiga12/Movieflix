package run.velixir.socialbotpro.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import run.velixir.socialbotpro.AppViewModel
import run.velixir.socialbotpro.v3.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val VBG = Color(0xFF0B0B0F)
private val VCARD = Color(0xFF15151C)
private val VMUTED = Color(0xFF9A9AA8)
private val VACCENT = Color(0xFFE1306C)
private val VOK = Color(0xFF7BE0A8)
private val VERR = Color(0xFFFF9A9A)
private val VWARN = Color(0xFFFFC46B)

@Composable
private fun VCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = VCARD),
        shape = RoundedCornerShape(12.dp),
    ) { Column(Modifier.padding(12.dp), content = content) }
}

@Composable
private fun VTitle(title: String, sub: String) {
    Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    Text(sub, color = VMUTED, fontSize = 12.sp)
    Spacer(Modifier.height(10.dp))
}

// ── 1. INSTAGRAM (WebView) ──────────────────────────────────────────────────

@Composable
fun V3InstagramScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val loading by InstagramWebViewManager.loading.collectAsStateWithLifecycle()
    val progress by InstagramWebViewManager.progress.collectAsStateWithLifecycle()
    val url by InstagramWebViewManager.currentUrl.collectAsStateWithLifecycle()
    val error by InstagramWebViewManager.loadError.collectAsStateWithLifecycle()
    val canGoBack by InstagramWebViewManager.canGoBack.collectAsStateWithLifecycle()
    val session by vm.v3Session.collectAsStateWithLifecycle()

    LaunchedEffect(url) { vm.v3RefreshSession() }

    Column(Modifier.fillMaxSize().background(VBG)) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = { InstagramWebViewManager.goBack() }, enabled = canGoBack) {
                Icon(Icons.Filled.ArrowBack, "Voltar", tint = if (canGoBack) Color.White else VMUTED)
            }
            IconButton(onClick = { InstagramWebViewManager.reload() }) {
                Icon(Icons.Filled.Refresh, "Atualizar", tint = Color.White)
            }
            Text(
                when (session.state) {
                    SessionState.CONECTADO -> "Conectado · @${session.username ?: "—"}"
                    SessionState.CARREGANDO -> "Carregando…"
                    SessionState.LOGIN_NECESSARIO -> "Entre na página oficial"
                    SessionState.SESSAO_EXPIRADA -> "Sessão expirada"
                    SessionState.VERIFICACAO_NECESSARIA -> "Verificação necessária"
                    SessionState.PERFIL_NAO_IDENTIFICADO -> "Perfil não identificado"
                    SessionState.ERRO -> "Erro"
                    SessionState.NAO_CONECTADO -> "Não conectado"
                },
                color = when (session.state) {
                    SessionState.CONECTADO -> VOK
                    SessionState.ERRO, SessionState.SESSAO_EXPIRADA -> VERR
                    SessionState.VERIFICACAO_NECESSARIA -> VWARN
                    else -> VMUTED
                },
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { vm.v3LogoutInstagram() }) { Text("Sair", color = VERR) }
        }
        if (loading) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
        if (error != null) {
            Text(error!!, color = VERR, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp))
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> InstagramWebViewManager.create(ctx) },
        )
    }
}

// ── 2. MEU INSTAGRAM (sessão e perfil) ──────────────────────────────────────

@Composable
fun V3MeuInstagramScreen(vm: AppViewModel) {
    val session by vm.v3Session.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(VBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        VTitle("Meu Instagram", "Sessão da WebView e perfil identificado")
        VCard {
            Text("Estado da sessão", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(session.state.name, color = if (session.state == SessionState.CONECTADO) VOK else VWARN, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            if (!session.detail.isNullOrBlank()) Text(session.detail!!, color = VMUTED, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text("Usuário: ${session.username?.let { "@$it" } ?: "—"}", color = Color.White, fontSize = 12.sp)
            Text("Nome: ${session.fullName ?: "—"}", color = Color.White, fontSize = 12.sp)
            if (session.lastUpdate > 0) {
                Text(
                    "Última atualização: " + SimpleDateFormat("dd/MM HH:mm:ss", Locale("pt", "BR")).format(Date(session.lastUpdate)),
                    color = VMUTED, fontSize = 11.sp,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.v3RefreshSession() }) { Text("Atualizar sessão") }
                OutlinedButton(onClick = { vm.v3CaptureProfile() }) { Text("Ler perfil da página") }
            }
        }
        VCard {
            Text("Como funciona", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                "O login é feito por você na página oficial do Instagram dentro da WebView (aba Instagram). " +
                    "A sessão fica salva nos cookies do app. O Social Bot PRO não guarda sua senha.",
                color = VMUTED, fontSize = 12.sp,
            )
        }
    }
}

// ── 3. MINHAS AUTOMAÇÕES (Central 3.0) ──────────────────────────────────────

@Composable
fun V3AutomationsScreen(vm: AppViewModel) {
    val configs by vm.v3Automations.collectAsStateWithLifecycle()
    val runningId by vm.v3EngineRunningId.collectAsStateWithLifecycle()
    val engineState by vm.v3EngineState.collectAsStateWithLifecycle()
    val engineStatus by vm.v3EngineStatus.collectAsStateWithLifecycle()
    val current by vm.v3EngineCurrent.collectAsStateWithLifecycle()
    val log by vm.v3EngineLog.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()

    var showForm by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(V3AutomationKind.PREPARAR_PUBLICACOES) }
    var maxItems by remember { mutableStateOf("20") }
    var interval by remember { mutableStateOf("15") }
    var maxRun by remember { mutableStateOf("20") }
    var maxHour by remember { mutableStateOf("20") }
    var maxDay by remember { mutableStateOf("60") }
    var maxDur by remember { mutableStateOf("60") }
    var startTime by remember { mutableStateOf("") }
    var endTime by remember { mutableStateOf("") }
    var days by remember { mutableStateOf("1,2,3,4,5,6,7") }
    var orderMode by remember { mutableStateOf("lista") }
    var pauseOnError by remember { mutableStateOf(false) }
    var requireConfirm by remember { mutableStateOf(true) }
    var expandedId by remember { mutableStateOf<Long?>(null) }
    var taskTitle by remember { mutableStateOf("") }
    var taskTarget by remember { mutableStateOf("") }
    var bulk by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(VBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        VTitle("Minhas Automações", "Central de automações personalizáveis")

        VCard {
            Text("Execução atual", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                "${engineState.name} · $engineStatus" + (current?.let { " · $it" } ?: ""),
                color = when (engineState) {
                    V3AutomationState.EXECUTANDO -> VOK
                    V3AutomationState.ERRO -> VERR
                    V3AutomationState.PAUSADA -> VWARN
                    else -> VMUTED
                },
                fontSize = 12.sp,
            )
            if (log.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(log.takeLast(4).joinToString("\n"), color = VMUTED, fontSize = 10.sp)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { vm.v3Pause() }, enabled = runningId != null) { Text("Pausar") }
                Button(onClick = { vm.v3Resume() }, enabled = runningId != null) { Text("Retomar") }
                OutlinedButton(onClick = { vm.v3Stop() }, enabled = runningId != null) { Text("Encerrar") }
            }
        }

        Spacer(Modifier.height(6.dp))
        Button(onClick = { showForm = !showForm }, modifier = Modifier.fillMaxWidth()) {
            Text(if (showForm) "Fechar formulário" else "NOVA AUTOMAÇÃO")
        }
        if (showForm) {
            VCard {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Descrição") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text("Modelo", color = VMUTED, fontSize = 11.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(V3AutomationKind.values().toList()) { k ->
                        FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label, fontSize = 10.sp) })
                    }
                }
                Text(kind.description, color = VMUTED, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = orderMode == "lista", onClick = { orderMode = "lista" }, label = { Text("Ordem da lista", fontSize = 10.sp) })
                    FilterChip(selected = orderMode == "aleatoria", onClick = { orderMode = "aleatoria" }, label = { Text("Aleatória", fontSize = 10.sp) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = maxItems, onValueChange = { maxItems = it.filter { c -> c.isDigit() } }, label = { Text("Máx. itens") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = interval, onValueChange = { interval = it.filter { c -> c.isDigit() } }, label = { Text("Intervalo (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = maxRun, onValueChange = { maxRun = it.filter { c -> c.isDigit() } }, label = { Text("Máx./execução") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = maxDur, onValueChange = { maxDur = it.filter { c -> c.isDigit() } }, label = { Text("Duração máx. (min)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = maxHour, onValueChange = { maxHour = it.filter { c -> c.isDigit() } }, label = { Text("Máx./hora") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = maxDay, onValueChange = { maxDay = it.filter { c -> c.isDigit() } }, label = { Text("Máx./dia") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Início (HH:mm)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("Fim (HH:mm)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = days, onValueChange = { days = it }, label = { Text("Dias (1=seg … 7=dom)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = pauseOnError, onCheckedChange = { pauseOnError = it })
                    Text("Pausar ao encontrar erro", color = VMUTED, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = requireConfirm, onCheckedChange = { requireConfirm = it })
                    Text("Exigir confirmação antes de cada tarefa", color = VMUTED, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = {
                    vm.v3CreateAutomation(
                        name = name, description = desc, kind = kind,
                        settings = V3AutomationSettings(
                            maxItems = maxItems.toIntOrNull() ?: 20,
                            orderMode = orderMode,
                            startTime = startTime, endTime = endTime, daysOfWeek = days,
                            intervalSeconds = interval.toIntOrNull() ?: 15,
                            maxPerRun = maxRun.toIntOrNull() ?: 20,
                            maxPerHour = maxHour.toIntOrNull() ?: 20,
                            maxPerDay = maxDay.toIntOrNull() ?: 60,
                            maxDurationMinutes = maxDur.toIntOrNull() ?: 60,
                            pauseOnError = pauseOnError,
                            requireConfirmation = requireConfirm,
                        ),
                    )
                    name = ""; desc = ""; showForm = false
                }) { Text("Criar automação") }
            }
        }
        if (message != null && messageTag == "v3") {
            Spacer(Modifier.height(6.dp))
            Text(message!!, color = VOK, fontSize = 12.sp)
        }

        Spacer(Modifier.height(8.dp))
        if (configs.isEmpty()) {
            VCard { Text("Nenhuma automação criada ainda.", color = VMUTED, fontSize = 12.sp) }
        }
        configs.forEach { cfg ->
            val tasks by vm.v3Tasks(cfg.id).collectAsStateWithLifecycle()
            val models = tasks.map { it.toModel() }
            val state = runCatching { V3AutomationState.valueOf(cfg.state) }.getOrDefault(V3AutomationState.PARADA)
            val prog = V3QueuePlanner.progress(models, state)
            VCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(cfg.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("${cfg.kind} · ${state.name}", color = VMUTED, fontSize = 11.sp)
                    }
                    Text("${prog.percent}%", color = VACCENT, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { prog.percent / 100f }, modifier = Modifier.fillMaxWidth())
                Text(
                    "Total ${prog.total} · Concluídas ${prog.done} · Pendentes ${prog.pending} · Erros ${prog.failed}",
                    color = VMUTED, fontSize = 11.sp,
                )
                if (prog.next != null) Text("Próxima: ${prog.next}", color = VMUTED, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = { vm.v3Start(cfg.id) }, enabled = runningId == null) { Text("Iniciar") }
                    OutlinedButton(onClick = { expandedId = if (expandedId == cfg.id) null else cfg.id }) {
                        Text(if (expandedId == cfg.id) "Fechar" else "Fila")
                    }
                    TextButton(onClick = { vm.v3DeleteAutomation(cfg.id) }) { Text("Excluir", color = VERR) }
                }
                if (expandedId == cfg.id) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = taskTitle, onValueChange = { taskTitle = it }, label = { Text("Título") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = taskTarget, onValueChange = { taskTarget = it }, label = { Text("Alvo (@ ou URL)") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = {
                        vm.v3AddTask(cfg.id, taskTitle.ifBlank { taskTarget }, taskTarget)
                        taskTitle = ""; taskTarget = ""
                    }) { Text("Adicionar tarefa") }
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(value = bulk, onValueChange = { bulk = it }, label = { Text("Vários alvos (um por linha)") }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = {
                        vm.v3AddTasksBulk(cfg.id, bulk.split("\n", ",", ";"))
                        bulk = ""
                    }) { Text("Adicionar em lote") }
                    Spacer(Modifier.height(4.dp))
                    tasks.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${t.position}. ${t.title.ifBlank { t.target }}", color = Color.White, fontSize = 12.sp)
                                Text("${t.status}${t.error?.let { " · $it" } ?: ""}", color = VMUTED, fontSize = 10.sp)
                            }
                            if (t.status == V3TaskStatus.AGUARDANDO_CONFIRMACAO.name) {
                                TextButton(onClick = { vm.v3ConfirmTask(t.id) }) { Text("Confirmar") }
                            }
                            TextButton(onClick = { vm.v3RemoveTask(t.id) }) { Text("×", color = VERR) }
                        }
                    }
                }
            }
        }
    }
}

// ── 4. PUBLICAÇÕES (MediaPublicationManager) ────────────────────────────────

@Composable
fun V3PublicationsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val media by vm.v3Media.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    var caption by remember { mutableStateOf("") }
    var hashtags by remember { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val items = uris.map { uri ->
            var name = ""
            var size = 0L
            runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0) name = c.getString(ni) ?: ""
                        if (si >= 0) size = c.getLong(si)
                    }
                }
            }
            MediaQueueItem(
                uri = uri.toString(),
                fileName = name,
                mimeType = context.contentResolver.getType(uri) ?: "",
                sizeBytes = size,
                caption = caption,
                hashtags = hashtags,
            )
        }
        vm.v3AddMedia(items)
    }

    Column(Modifier.fillMaxSize().background(VBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        VTitle("Publicações", "Fila persistente de mídias e publicação assistida")
        VCard {
            Text("Selecionar mídias", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            OutlinedTextField(value = caption, onValueChange = { caption = it }, label = { Text("Legenda padrão") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = hashtags, onValueChange = { hashtags = it }, label = { Text("Hashtags padrão") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { picker.launch(arrayOf("image/*", "video/*")) }) { Text("Escolher mídias") }
                OutlinedButton(onClick = { vm.v3PrepareNextMedia() }, enabled = media.isNotEmpty()) { Text("Preparar próxima") }
            }
            Text(
                "A publicação é assistida: o app prepara o item e abre o Instagram na WebView. " +
                    "Só marca PUBLICADA_CONFIRMADA quando você confirma.",
                color = VMUTED, fontSize = 11.sp,
            )
        }
        if (message != null && messageTag == "v3") Text(message!!, color = VOK, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Text("${media.size} mídia(s) na fila", color = VMUTED, fontSize = 12.sp)
        media.forEach { m ->
            VCard {
                Text("${m.position}. ${m.fileName.ifBlank { m.uri.takeLast(30) }}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("${m.mimeType} · ${m.sizeBytes / 1024} KB · ${m.state}", color = VMUTED, fontSize = 11.sp)
                if (m.caption.isNotBlank()) Text("Legenda: ${m.caption}", color = VMUTED, fontSize = 11.sp)
                if (m.result != null) Text(m.result!!, color = VMUTED, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (m.state == MediaState.AGUARDANDO_CONFIRMACAO.name) {
                        TextButton(onClick = { vm.v3ConfirmPublished(m.id) }) { Text("Confirmar publicação") }
                        TextButton(onClick = { vm.v3MarkUnconfirmed(m.id) }) { Text("Não confirmado") }
                    }
                    TextButton(onClick = { vm.v3RemoveMedia(m.id) }) { Text("Remover", color = VERR) }
                }
            }
        }
    }
}

// ── 5. HISTÓRICO ────────────────────────────────────────────────────────────

@Composable
fun V3HistoryScreen(vm: AppViewModel) {
    val events by vm.v3Events.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale("pt", "BR")) }
    Column(Modifier.fillMaxSize().background(VBG).padding(16.dp)) {
        VTitle("Histórico", "Eventos reais registrados pelo motor")
        if (events.isEmpty()) {
            VCard { Text("Nenhum evento registrado ainda.", color = VMUTED, fontSize = 12.sp) }
        } else {
            LazyColumn {
                items(events) { e ->
                    VCard {
                        Text("${e.automationName} · ${e.action}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("${e.result} · ${fmt.format(Date(e.timestamp))} · ${e.durationMs} ms", color = VMUTED, fontSize = 11.sp)
                        if (!e.detail.isNullOrBlank()) Text(e.detail!!, color = VMUTED, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

// ── 6. RELATÓRIOS ───────────────────────────────────────────────────────────

@Composable
fun V3ReportsScreen(vm: AppViewModel) {
    val events by vm.v3Events.collectAsStateWithLifecycle()
    val now = System.currentTimeMillis()
    val rows = events.map { V3EventRow(it.timestamp, it.automationId, it.automationName, it.action, it.result, it.detail, it.durationMs) }
    val periods = listOf(
        "Hoje" to (now - 24 * 3600_000L),
        "Últimas 24h" to (now - 24 * 3600_000L),
        "Últimos 7 dias" to (now - 7 * 24 * 3600_000L),
        "Últimos 30 dias" to (now - 30 * 24 * 3600_000L),
    )
    Column(Modifier.fillMaxSize().background(VBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        VTitle("Relatórios", "Números calculados do banco real")
        periods.forEach { (label, from) ->
            val r = V3ReportBuilder.build(rows, from, now)
            VCard {
                Text(label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text("Total ${r.total} · Sucessos ${r.success} · Falhas ${r.failures} · Canceladas ${r.cancelled} · Pendentes ${r.pending}", color = VMUTED, fontSize = 11.sp)
                Text("Publicações confirmadas ${r.confirmedPublications} · Não confirmados ${r.unconfirmedResults}", color = VMUTED, fontSize = 11.sp)
                if (r.byAutomation.isNotEmpty()) {
                    Text("Por automação: " + r.byAutomation.entries.joinToString(", ") { "${it.key}=${it.value}" }, color = VMUTED, fontSize = 10.sp)
                }
            }
        }
    }
}

// ── 7. SEGUIDORES (listas de perfis) ────────────────────────────────────────

@Composable
fun V3FollowersScreen(vm: AppViewModel) {
    val collections by vm.v3Collections.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var users by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(VBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        VTitle("Seguidores", "Listas de perfis organizadas por você")
        VCard {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome da lista") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = users, onValueChange = { users = it }, label = { Text("Usuários (um por linha)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Observação") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                vm.v3SaveCollection(name, users.split("\n", ",", ";"), note)
                name = ""; users = ""; note = ""
            }) { Text("Salvar lista") }
            Text("O app não inventa seguidores: as listas vêm do que você importa ou digita.", color = VMUTED, fontSize = 11.sp)
        }
        collections.forEach { c ->
            VCard {
                Text(c.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(c.usernamesJson, color = VMUTED, fontSize = 11.sp)
                if (c.note.isNotBlank()) Text(c.note, color = VMUTED, fontSize = 11.sp)
                TextButton(onClick = { vm.v3DeleteCollection(c.id) }) { Text("Excluir", color = VERR) }
            }
        }
    }
}

// ── 8. MENSAGENS (modelos) ──────────────────────────────────────────────────

@Composable
fun V3MessagesScreen(vm: AppViewModel) {
    val templates by vm.v3Templates.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Geral") }
    Column(Modifier.fillMaxSize().background(VBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        VTitle("Mensagens", "Modelos personalizados e rascunhos")
        VCard {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome do modelo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Categoria") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Texto (use {nome} como variável)") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Button(onClick = {
                vm.v3SaveTemplate(name, body, category)
                name = ""; body = ""
            }) { Text("Salvar modelo") }
            Text("O envio é manual: o app prepara o texto e abre a conversa na WebView.", color = VMUTED, fontSize = 11.sp)
        }
        templates.forEach { t ->
            VCard {
                Text("${t.name} · ${t.category}", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(t.body, color = VMUTED, fontSize = 12.sp)
                TextButton(onClick = { vm.v3DeleteTemplate(t.id) }) { Text("Excluir", color = VERR) }
            }
        }
    }
}
