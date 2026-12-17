package run.velixir.socialbotpro.ui

import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONArray
import run.velixir.socialbotpro.AppViewModel
import run.velixir.socialbotpro.local.FollowerDiffCalculator
import run.velixir.socialbotpro.local.LocalBridge
import run.velixir.socialbotpro.local.LocalTaskStatus
import run.velixir.socialbotpro.local.LocalTaskType
import run.velixir.socialbotpro.local.MessageTemplateRenderer
import run.velixir.socialbotpro.local.ReportCalculator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PBG = Color(0xFF0B0B0F)
private val PCARD = Color(0xFF15151C)
private val PMUTED = Color(0xFF9A9AA8)
private val PACCENT = Color(0xFFE1306C)
private val POK = Color(0xFF7BE0A8)
private val PERR = Color(0xFFFF9A9A)
private val PWARN = Color(0xFFFFC46B)

@Composable
private fun PTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = PMUTED, fontSize = 12.sp)
    }
}

@Composable
private fun PCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = PCARD),
        shape = RoundedCornerShape(14.dp),
    ) { Column(Modifier.padding(12.dp), content = content) }
}

@Composable
private fun PStat(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = PCARD),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(label, color = PMUTED, fontSize = 10.sp)
        }
    }
}

@Composable
private fun PFeedback(vm: AppViewModel, tag: String) {
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    if (message != null && messageTag == tag) {
        Spacer(Modifier.height(6.dp))
        Text(message!!, color = POK, fontSize = 12.sp)
    }
}

// ── 2. SEGUIDORES ────────────────────────────────────────────────────────────

@Composable
fun ProFollowersScreen(vm: AppViewModel) {
    val profile by vm.localProfile.collectAsStateWithLifecycle()
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    val snapshots by vm.localSnapshots.collectAsStateWithLifecycle()
    val followingSnaps by vm.localFollowingSnapshots.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf("Todas") }
    var tab by remember { mutableStateOf(0) }

    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.importFollowers(uri, uri.lastPathSegment ?: "importacao") }

    val categories = listOf("Todas", "Novo contato", "Interessado", "Conversando", "Cliente", "Não interessado", "Não contatar")
    val filtered = contacts.filter {
        (categoryFilter == "Todas" || it.category == categoryFilter) &&
            (query.isBlank() || it.username.contains(query, ignoreCase = true))
    }

    val latestFollowers = remember(snapshots) {
        snapshots.firstOrNull()?.let { s ->
            runCatching { JSONArray(s.usernamesJson).let { a -> (0 until a.length()).map { a.getString(it) } } }
                .getOrDefault(emptyList())
        } ?: emptyList()
    }
    val previousFollowers = remember(snapshots) {
        snapshots.getOrNull(1)?.let { s ->
            runCatching { JSONArray(s.usernamesJson).let { a -> (0 until a.length()).map { a.getString(it) } } }
                .getOrDefault(emptyList())
        } ?: emptyList()
    }
    val latestFollowing = remember(followingSnaps) {
        followingSnaps.firstOrNull()?.let { s ->
            runCatching { JSONArray(s.usernamesJson).let { a -> (0 until a.length()).map { a.getString(it) } } }
                .getOrDefault(emptyList())
        } ?: emptyList()
    }
    val diff = remember(latestFollowers, previousFollowers, latestFollowing) {
        FollowerDiffCalculator.diff(previousFollowers, latestFollowers, latestFollowing)
    }

    Column(Modifier.fillMaxSize().background(PBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        PTitle("Seguidores", "Contatos importados localmente e listas capturadas da tela")

        PCard {
            Text("Perfil conectado (Instagram Local)", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            if (profile == null) {
                Text("Nenhum perfil capturado ainda. Abra seu perfil no Instagram e toque em ATUALIZAR PERFIL.", color = PMUTED, fontSize = 12.sp)
            } else {
                Text(profile!!.username?.let { "@$it" } ?: "Usuário não visível", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (!profile!!.fullName.isNullOrBlank()) Text(profile!!.fullName!!, color = PMUTED, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PStat("Seguidores", profile!!.followers?.toString() ?: "—", Modifier.weight(1f))
                    PStat("Seguindo", profile!!.following?.toString() ?: "—", Modifier.weight(1f))
                    PStat("Posts", profile!!.posts?.toString() ?: "—", Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.captureLocalProfile() }, modifier = Modifier.weight(1f)) { Text("ATUALIZAR PERFIL", fontSize = 11.sp) }
                OutlinedButton(onClick = { LocalBridge.openInstagram(context) }, modifier = Modifier.weight(1f)) { Text("ABRIR INSTAGRAM", fontSize = 11.sp) }
            }
        }
        PFeedback(vm, "followers")

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Importados (${contacts.size})", fontSize = 11.sp) })
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("Listas capturadas", fontSize = 11.sp) })
        }
        Spacer(Modifier.height(8.dp))

        if (tab == 0) {
            Button(onClick = { picker.launch(arrayOf("text/*", "application/json", "*/*")) }) {
                Icon(Icons.Filled.Upload, null); Spacer(Modifier.width(6.dp)); Text("Importar TXT / CSV / JSON")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Pesquisar @usuário") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(categories) { opt ->
                    FilterChip(selected = opt == categoryFilter, onClick = { categoryFilter = opt }, label = { Text(opt, fontSize = 11.sp) })
                }
            }
            Spacer(Modifier.height(6.dp))
            if (filtered.isEmpty()) {
                Text(
                    if (contacts.isEmpty()) "Nenhum contato importado. Use o botão acima com o arquivo exportado pelo Instagram."
                    else "Nenhum contato encontrado com esse filtro.",
                    color = PMUTED, fontSize = 12.sp,
                )
            }
            filtered.take(200).forEach { c ->
                ContactRow(c) { updated -> vm.updateContact(updated) }
            }
            if (filtered.size > 200) {
                Text("Mostrando 200 de ${filtered.size}. Use a pesquisa para refinar.", color = PMUTED, fontSize = 11.sp)
            }
        } else {
            Text(
                "As listas abaixo são capturadas dos textos visíveis da tela do Instagram (não vêm de API). " +
                    "Abra a lista no Instagram e toque em CAPTURAR.",
                color = PMUTED, fontSize = 11.sp,
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.captureFollowerSnapshot("followers") }, modifier = Modifier.weight(1f)) { Text("CAPTURAR SEGUIDORES", fontSize = 10.sp) }
                OutlinedButton(onClick = { vm.captureFollowerSnapshot("following") }, modifier = Modifier.weight(1f)) { Text("CAPTURAR SEGUINDO", fontSize = 10.sp) }
            }
            Spacer(Modifier.height(8.dp))
            if (latestFollowers.isEmpty()) {
                Text("Nenhuma lista de seguidores capturada ainda.", color = PMUTED, fontSize = 12.sp)
            } else {
                PCard {
                    Text("Comparação com a captura anterior", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Novos: ${diff.newFollowers.size} · Deixaram de seguir: ${diff.lostFollowers.size}", color = POK, fontSize = 12.sp)
                    Text("Não seguem de volta: ${diff.notFollowingBack.size} · Mútuos: ${diff.mutual.size}", color = PMUTED, fontSize = 12.sp)
                    if (diff.newFollowers.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Novos: " + diff.newFollowers.take(20).joinToString(", ") { "@$it" }, color = Color.White, fontSize = 11.sp)
                    }
                    if (diff.lostFollowers.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("Saíram: " + diff.lostFollowers.take(20).joinToString(", ") { "@$it" }, color = PERR, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Capturas de seguidores: ${snapshots.size} · de seguindo: ${followingSnaps.size}", color = PMUTED, fontSize = 11.sp)
                snapshots.take(5).forEach { s ->
                    val fmt = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))
                    Text("${fmt.format(Date(s.capturedAt))} — ${s.count} usuários", color = PMUTED, fontSize = 11.sp)
                }
            }
        }
    }
}

// ── 3. MENSAGENS ─────────────────────────────────────────────────────────────

@Composable
fun ProMessagesScreen(vm: AppViewModel) {
    val templates by vm.templates.collectAsStateWithLifecycle()
    val logs by vm.localMessageLogs.collectAsStateWithLifecycle()
    val contacts by vm.contacts.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("Olá {nome}! Tudo bem?") }
    var target by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

    Column(Modifier.fillMaxSize().background(PBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        PTitle("Mensagens", "Modelos, variáveis e envio individual com confirmação")
        Text(
            "O envio é feito pelo Instagram Local, uma conversa por vez, com confirmação explícita. " +
                "Não há disparo em massa nem mensagem para quem não é elegível.",
            color = PMUTED, fontSize = 11.sp,
        )
        Spacer(Modifier.height(8.dp))

        PCard {
            Text("Novo modelo", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome do modelo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Mensagem") }, modifier = Modifier.fillMaxWidth().height(110.dp))
            Spacer(Modifier.height(4.dp))
            Text("Variáveis: " + MessageTemplateRenderer.variables.joinToString("  "), color = PMUTED, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            Button(onClick = { if (name.isNotBlank() && body.isNotBlank()) { vm.saveTemplate(name, body); name = "" } }) {
                Text("Salvar modelo")
            }
        }
        PFeedback(vm, "messages")

        Spacer(Modifier.height(8.dp))
        PCard {
            Text("Preparar mensagem individual", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("Usuário (sem @)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = preview, onValueChange = { preview = it }, label = { Text("Texto da mensagem") }, modifier = Modifier.fillMaxWidth().height(100.dp))
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    if (target.isNotBlank() && preview.isNotBlank()) {
                        vm.prepareLocalMessage(target, preview)
                        preview = ""
                    }
                }) { Text("Preparar envio") }
                OutlinedButton(onClick = {
                    val c = contacts.firstOrNull { it.username.equals(target.removePrefix("@"), ignoreCase = true) }
                    preview = MessageTemplateRenderer.render(body, c?.displayName, target)
                }) { Text("Usar modelo") }
            }
            Spacer(Modifier.height(4.dp))
            Text("A mensagem entra na fila da aba Local e só é enviada após você confirmar.", color = PMUTED, fontSize = 11.sp)
        }

        Spacer(Modifier.height(10.dp))
        Text("Modelos salvos (${templates.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (templates.isEmpty()) Text("Nenhum modelo salvo.", color = PMUTED, fontSize = 12.sp)
        templates.forEach { t ->
            PCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(t.name, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.deleteTemplate(t.id) }) { Icon(Icons.Filled.Delete, null, tint = PMUTED) }
                }
                Text(t.body, color = PMUTED, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("Histórico de mensagens (${logs.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (logs.isEmpty()) Text("Nenhuma mensagem preparada ainda.", color = PMUTED, fontSize = 12.sp)
        logs.take(50).forEach { l ->
            PCard {
                Text("@${l.username} · ${l.status}", color = if (l.status == "FALHA") PERR else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(l.body, color = PMUTED, fontSize = 11.sp)
                Text(fmt.format(Date(l.createdAt)), color = PMUTED, fontSize = 10.sp)
            }
        }
    }
}

// ── 4. INTERAÇÕES ────────────────────────────────────────────────────────────

@Composable
fun ProInteractionsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val tasks by vm.localTasks.collectAsStateWithLifecycle()
    val logs by vm.localLogs.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

    Column(Modifier.fillMaxSize().background(PBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        PTitle("Interações", "Publicações, comentários e stories pelo Instagram Local")
        Text(
            "A API oficial não permite curtir publicações/stories nem listar seguidores de terceiros. " +
                "Aqui as ações são executadas na interface do Instagram, com limites e registro real do que aconteceu.",
            color = PMUTED, fontSize = 11.sp,
        )
        Spacer(Modifier.height(8.dp))

        PCard {
            Text("Ações disponíveis", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            val actions = listOf(
                LocalTaskType.LIKE_POST to "Curtir publicação",
                LocalTaskType.LIKE_STORY to "Curtir story",
                LocalTaskType.COMMENT to "Comentar publicação",
                LocalTaskType.OPEN_FOLLOWERS to "Abrir seguidores",
                LocalTaskType.OPEN_FOLLOWING to "Abrir seguindo",
                LocalTaskType.OPEN_ACTIVITY to "Abrir sua atividade",
                LocalTaskType.OPEN_NOTIFICATIONS to "Abrir notificações",
                LocalTaskType.OPEN_EXPLORE to "Abrir explorar",
                LocalTaskType.OPEN_REELS to "Abrir reels",
            )
            actions.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { (type, label) ->
                        OutlinedButton(
                            onClick = { vm.addLocalTask(type, "", "") },
                            modifier = Modifier.weight(1f),
                        ) { Text(label, fontSize = 10.sp) }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(4.dp))
            Button(onClick = { LocalBridge.openInstagram(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("ABRIR INSTAGRAM")
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Tarefas de interação", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        val inter = tasks.filter { it.type in setOf("LIKE_POST", "LIKE_STORY", "COMMENT", "OPEN_FOLLOWERS", "OPEN_FOLLOWING", "OPEN_ACTIVITY", "OPEN_NOTIFICATIONS", "OPEN_EXPLORE", "OPEN_REELS") }
        if (inter.isEmpty()) Text("Nenhuma tarefa de interação criada.", color = PMUTED, fontSize = 12.sp)
        inter.take(30).forEach { t ->
            PCard {
                Text("${t.type} · ${t.status}", color = if (t.status == "FALHA") PERR else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (t.targetUsername.isNotBlank()) Text("@${t.targetUsername}", color = PMUTED, fontSize = 11.sp)
                if (!t.error.isNullOrBlank()) Text(t.error!!, color = PERR, fontSize = 11.sp)
                Text(fmt.format(Date(t.createdAt)), color = PMUTED, fontSize = 10.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Atividades registradas (${logs.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (logs.isEmpty()) Text("Nenhuma atividade registrada.", color = PMUTED, fontSize = 12.sp)
        logs.take(30).forEach { l ->
            Text("${fmt.format(Date(l.timestamp))} · ${l.action} — ${l.result}${l.detail?.let { " · $it" } ?: ""}", color = if (l.result == "ERRO") PERR else PMUTED, fontSize = 11.sp)
        }
    }
}

// ── 5. AUTOMAÇÕES ────────────────────────────────────────────────────────────

@Composable
fun ProAutomationsScreen(vm: AppViewModel) {
    val tasks by vm.localTasks.collectAsStateWithLifecycle()
    val logs by vm.localLogs.collectAsStateWithLifecycle()
    val running by vm.localRunning.collectAsStateWithLifecycle()
    val paused by vm.localPaused.collectAsStateWithLifecycle()
    val status by vm.localStatus.collectAsStateWithLifecycle()
    val stepLog by vm.localStepLog.collectAsStateWithLifecycle()
    var showForm by remember { mutableStateOf(false) }
    var type by remember { mutableStateOf(LocalTaskType.FOLLOW) }
    var target by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }

    Column(Modifier.fillMaxSize().background(PBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        PTitle("Automações", "Fila local com confirmação, limites e histórico real")
        PCard {
            Text("Execução", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                when {
                    paused -> "PAUSADO"
                    running -> "EXECUTANDO"
                    else -> "PARADO"
                } + " · $status",
                color = if (running && !paused) POK else PMUTED, fontSize = 12.sp,
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.startLocalRunner() }, enabled = !running, modifier = Modifier.weight(1f)) { Text("INICIAR") }
                OutlinedButton(onClick = { if (paused) vm.resumeLocalRunner() else vm.pauseLocalRunner() }, enabled = running, modifier = Modifier.weight(1f)) {
                    Text(if (paused) "RETOMAR" else "PAUSAR")
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { vm.stopLocalRunner() }, enabled = running, modifier = Modifier.fillMaxWidth()) { Text("ENCERRAR") }
            if (stepLog.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(stepLog.takeLast(4).joinToString("\n"), color = PMUTED, fontSize = 10.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(onClick = { showForm = !showForm }) { Text(if (showForm) "Fechar" else "NOVA TAREFA") }
        if (showForm) {
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LocalTaskType.values().toList()) { t ->
                    FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label, fontSize = 10.sp) })
                }
            }
            Spacer(Modifier.height(6.dp))
            if (type != LocalTaskType.OPEN_HOME) {
                OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("Usuário (sem @)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
            }
            if (type == LocalTaskType.SEND_DM || type == LocalTaskType.COMMENT) {
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Mensagem") }, modifier = Modifier.fillMaxWidth().height(100.dp))
                Spacer(Modifier.height(6.dp))
            }
            Button(onClick = {
                vm.addLocalTask(type, target, text)
                target = ""; text = ""; showForm = false
            }) { Text("Adicionar à fila") }
        }
        PFeedback(vm, "local")

        Spacer(Modifier.height(10.dp))
        Text("Fila (${tasks.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        if (tasks.isEmpty()) Text("Nenhuma tarefa na fila.", color = PMUTED, fontSize = 12.sp)
        tasks.take(60).forEach { t ->
            PCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${t.type} · ${t.status}", color = when (t.status) {
                            "FALHA" -> PERR
                            "CONCLUIDA" -> POK
                            else -> Color.White
                        }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (t.targetUsername.isNotBlank()) Text("@${t.targetUsername}", color = PMUTED, fontSize = 11.sp)
                        if (!t.error.isNullOrBlank()) Text(t.error!!, color = PERR, fontSize = 11.sp)
                        Text(fmt.format(Date(t.createdAt)), color = PMUTED, fontSize = 10.sp)
                    }
                    if (t.status == LocalTaskStatus.AGUARDANDO_CONFIRMACAO.name || t.status == LocalTaskStatus.PENDENTE.name) {
                        TextButton(onClick = { vm.confirmLocalTask(t.id) }) { Text("Confirmar", fontSize = 11.sp) }
                    }
                    if (t.status in setOf("PENDENTE", "AGUARDANDO_CONFIRMACAO", "CONFIRMADA")) {
                        IconButton(onClick = { vm.cancelLocalTask(t.id) }) { Icon(Icons.Filled.Close, null, tint = PMUTED) }
                    }
                    IconButton(onClick = { vm.deleteLocalTask(t.id) }) { Icon(Icons.Filled.Delete, null, tint = PMUTED) }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Histórico de execução (${logs.size})", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        logs.take(40).forEach { l ->
            Text("${fmt.format(Date(l.timestamp))} · ${l.action} — ${l.result}${l.detail?.let { " · $it" } ?: ""}", color = if (l.result == "ERRO") PERR else PMUTED, fontSize = 11.sp)
        }
    }
}

// ── 6. RELATÓRIOS ────────────────────────────────────────────────────────────

@Composable
fun ProReportsScreen(vm: AppViewModel) {
    val logs by vm.localLogs.collectAsStateWithLifecycle()
    val tasks by vm.localTasks.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var period by remember { mutableStateOf(0) } // 0 = dia, 1 = semana
    val now = System.currentTimeMillis()
    val from = if (period == 0) now - 86_400_000L else now - 7 * 86_400_000L
    val rows = remember(logs) { logs.map { ReportCalculator.LogRow(it.timestamp, it.action, it.result) } }
    val stats = remember(rows, period) { ReportCalculator.stats(rows, from, now) }
    val series = remember(rows) { ReportCalculator.dailySeries(rows, now, 7) }
    val maxDay = remember(series) { series.maxOfOrNull { it.second.total } ?: 0 }
    val fmt = remember { SimpleDateFormat("dd/MM", Locale("pt", "BR")) }

    Column(Modifier.fillMaxSize().background(PBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        PTitle("Relatórios", "Estatísticas reais das ações executadas no aparelho")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = period == 0, onClick = { period = 0 }, label = { Text("Últimas 24h", fontSize = 11.sp) })
            FilterChip(selected = period == 1, onClick = { period = 1 }, label = { Text("Últimos 7 dias", fontSize = 11.sp) })
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PStat("Execuções", stats.total.toString(), Modifier.weight(1f))
            PStat("Sucessos", stats.success.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PStat("Falhas", stats.failures.toString(), Modifier.weight(1f))
            PStat("Taxa de sucesso", "${stats.successRate}%", Modifier.weight(1f))
        }

        Spacer(Modifier.height(10.dp))
        PCard {
            Text("Últimos 7 dias", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            series.forEach { (ts, st) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    Text(fmt.format(Date(ts)), color = PMUTED, fontSize = 10.sp, modifier = Modifier.width(40.dp))
                    Box(
                        Modifier.weight(1f).height(10.dp).background(Color(0xFF23232E), RoundedCornerShape(4.dp)),
                    ) {
                        val frac = if (maxDay == 0) 0f else st.total.toFloat() / maxDay
                        if (frac > 0f) {
                            Box(Modifier.fillMaxWidth(frac).height(10.dp).background(PACCENT, RoundedCornerShape(4.dp)))
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("${st.success}/${st.total}", color = PMUTED, fontSize = 10.sp, modifier = Modifier.width(40.dp))
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        PCard {
            Text("Por tipo de ação", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (stats.byAction.isEmpty()) Text("Nenhuma ação no período.", color = PMUTED, fontSize = 12.sp)
            stats.byAction.forEach { (k, v) -> Text("$k: $v", color = PMUTED, fontSize = 12.sp) }
        }

        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            val sb = StringBuilder()
            sb.appendLine("MovieFlix Social Bot PRO — Relatório")
            sb.appendLine("Período: ${if (period == 0) "últimas 24h" else "últimos 7 dias"}")
            sb.appendLine("Execuções: ${stats.total} | Sucessos: ${stats.success} | Falhas: ${stats.failures} | Taxa: ${stats.successRate}%")
            sb.appendLine("Tarefas na fila: ${tasks.size}")
            sb.appendLine("Por ação: " + stats.byAction.entries.joinToString(", ") { "${it.key}=${it.value}" })
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Relatório Social Bot PRO")
                putExtra(Intent.EXTRA_TEXT, sb.toString())
            }
            context.startActivity(Intent.createChooser(send, "Exportar relatório"))
        }, modifier = Modifier.fillMaxWidth()) { Text("EXPORTAR RELATÓRIO") }
    }
}

// ── 7. CONFIGURAÇÕES ─────────────────────────────────────────────────────────

@Composable
fun ProSettingsScreen(vm: AppViewModel) {
    val user by vm.user.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val profile by vm.localProfile.collectAsStateWithLifecycle()
    val connected by vm.localAccessibilityConnected.collectAsStateWithLifecycle()
    var notifGranted by remember {
        mutableStateOf(
            android.os.Build.VERSION.SDK_INT < 33 ||
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> notifGranted = granted }
    var preset by remember { mutableStateOf("padrao") }
    var showMeta by remember { mutableStateOf(false) }

    if (showMeta) {
        Column(Modifier.fillMaxSize().background(PBG)) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                OutlinedButton(onClick = { showMeta = false }) { Text("Voltar") }
                Spacer(Modifier.width(10.dp))
                Text("Integração Meta", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            MetaIntegrationScreen(vm)
        }
        return
    }

    Column(Modifier.fillMaxSize().background(PBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        PTitle("Configurações", "Conta, permissões, execução e diagnóstico")
        PCard {
            Text("Conta", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("Usuário: ${user?.username ?: "—"}", color = Color.White, fontSize = 12.sp)
            Text("Versão: ${run.velixir.socialbotpro.BuildConfig.VERSION_NAME} (${run.velixir.socialbotpro.BuildConfig.VERSION_CODE})", color = PMUTED, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { vm.logout() }) { Text("Sair da conta") }
        }

        Spacer(Modifier.height(8.dp))
        PCard {
            Text("Integração oficial Meta / Instagram", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("OAuth próprio do Social Bot PRO, permissões, webhook e diagnóstico.", color = PMUTED, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            Button(onClick = { showMeta = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir integração Meta / Instagram")
            }
        }

        Spacer(Modifier.height(8.dp))
        PCard {
            Text("Notificações", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(if (notifGranted) "Permissão concedida." else "Permissão não concedida — a notificação persistente pode não aparecer.", color = if (notifGranted) POK else PWARN, fontSize = 12.sp)
            if (!notifGranted) {
                Spacer(Modifier.height(6.dp))
                Button(onClick = { permLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }) { Text("Permitir notificações") }
            }
        }

        Spacer(Modifier.height(8.dp))
        PCard {
            Text("Execução e limites", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("Intervalo mínimo, teto por hora e por dia aplicados às ações locais.", color = PMUTED, fontSize = 11.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("conservador" to "Conservador", "padrao" to "Padrão", "relaxado" to "Relaxado").forEach { (k, label) ->
                    FilterChip(selected = preset == k, onClick = { preset = k; vm.setLocalLimitsPreset(k) }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { LocalBridge.openAppDetailsSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("Configurações do app (bateria / restrições)", fontSize = 11.sp)
            }
        }
        PFeedback(vm, "settings")

        Spacer(Modifier.height(8.dp))
        PCard {
            val eventCount by vm.localEventCount.collectAsStateWithLifecycle()
            val lastEventAt by vm.localLastEventAt.collectAsStateWithLifecycle()
            val lastError by vm.localLastError.collectAsStateWithLifecycle()
            val screen by vm.localScreen.collectAsStateWithLifecycle()
            val fmt = remember { java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale("pt", "BR")) }
            Text("Diagnóstico", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text("Instagram instalado: ${if (LocalBridge.isInstagramInstalled(context)) "sim" else "não"}", color = PMUTED, fontSize = 12.sp)
            Text("Serviço declarado no manifesto: sim", color = PMUTED, fontSize = 12.sp)
            Text("Acessibilidade ativada: ${if (LocalBridge.isEnabledInSettings(context)) "sim" else "não"}", color = PMUTED, fontSize = 12.sp)
            Text("Serviço conectado (instância ativa): ${if (connected) "sim" else "não"}", color = PMUTED, fontSize = 12.sp)
            Text("Eventos recebidos: $eventCount", color = PMUTED, fontSize = 12.sp)
            Text("Último evento: ${if (lastEventAt > 0) fmt.format(java.util.Date(lastEventAt)) else "nenhum"}", color = PMUTED, fontSize = 12.sp)
            Text("Tela detectada: ${screen.name}", color = PMUTED, fontSize = 12.sp)
            Text("Perfil capturado: ${profile?.username?.let { "@$it" } ?: "—"}", color = PMUTED, fontSize = 12.sp)
            if (!lastError.isNullOrBlank()) {
                Text("Último erro: $lastError", color = PWARN, fontSize = 11.sp)
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { LocalBridge.openAccessibilitySettings(context) }, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir Acessibilidade do Android", fontSize = 11.sp)
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(
                onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "Diagnóstico Social Bot PRO")
                        putExtra(android.content.Intent.EXTRA_TEXT, vm.diagnosticReport())
                    }
                    try {
                        context.startActivity(android.content.Intent.createChooser(send, "Enviar diagnóstico"))
                    } catch (_: Exception) {}
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Compartilhar diagnóstico", fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        PCard {
            Text("Modo Instagram Local", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(
                "Desconectar o modo local apenas para a execução; nenhum contato, histórico ou configuração é apagado.",
                color = PMUTED, fontSize = 11.sp,
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { vm.stopLocalRunner() }, modifier = Modifier.fillMaxWidth()) { Text("Desconectar modo local (parar execução)") }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "O app não armazena senha do Instagram, não lê cookies/tokens internos e não executa ações ocultas. " +
                "A execução depende do serviço de acessibilidade ativo e do Instagram aberto na tela.",
            color = Color(0xFF6E6E7A), fontSize = 11.sp,
        )
    }
}
