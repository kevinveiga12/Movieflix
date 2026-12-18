package run.velixir.smartbotai.ui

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import run.velixir.smartbotai.AppViewModel
import run.velixir.smartbotai.data.TaskConfig
import run.velixir.smartbotai.engine.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Section(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    DASHBOARD("Dashboard", Icons.Filled.Dashboard),
    VISION("Smart Vision", Icons.Filled.Visibility),
    TASKS("Tarefas", Icons.Filled.PlaylistPlay),
    MESSAGES("Mensagens", Icons.Filled.Chat),
    REPLY("Smart Reply", Icons.Filled.AutoAwesome),
    MARKETING("Marketing", Icons.Filled.Campaign),
    CONTENT("Conteúdo", Icons.Filled.Movie),
    CONTACTS("Contatos", Icons.Filled.Contacts),
    HISTORY("Histórico", Icons.Filled.History),
    SETTINGS("Configurações", Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: AppViewModel) {
    var tab by remember { mutableStateOf(Section.DASHBOARD) }
    val status by vm.status.collectAsState()
    val connected by vm.connected.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Smart Bot AI", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Instagram · Vision Engine", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                Section.entries.take(5).forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, t.label) },
                        label = { Text(t.label, fontSize = 9.sp) },
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // Menu horizontal com todas as seções
            ScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 8.dp) {
                Section.entries.forEach { t ->
                    Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label, fontSize = 11.sp) })
                }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    Section.DASHBOARD -> Dashboard(vm, status, connected)
                    Section.VISION -> VisionScreen(vm)
                    Section.TASKS -> TasksScreen(vm, status)
                    Section.MESSAGES -> MessagesScreen(vm)
                    Section.REPLY -> ReplyScreen(vm)
                    Section.MARKETING -> MarketingScreen(vm)
                    Section.CONTENT -> ContentScreen(vm)
                    Section.CONTACTS -> ContactsScreen(vm)
                    Section.HISTORY -> HistoryScreen(vm)
                    Section.SETTINGS -> SettingsScreen(vm)
                }
            }
        }
    }
}

@Composable
fun CardBox(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
fun Dashboard(vm: AppViewModel, status: RunStatus, connected: Boolean) {
    val acc = vm.accessibilityEnabled()
    val ig = vm.instagramInstalled()
    val history by vm.history.collectAsState()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Estado do sistema") {
            StatusRow("Serviço de acessibilidade", if (acc) "Ativo" else "Desativado", acc)
            StatusRow("Instagram instalado", if (ig) "Sim" else "Não", ig)
            StatusRow("Motor conectado", if (connected) "Sim" else "Aguardando", connected)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.openAccessibility() }) { Text("Ativar acessibilidade") }
                OutlinedButton(onClick = { vm.openInstagram() }) { Text("Abrir Instagram") }
            }
        }
        CardBox("Execução atual") {
            Text(status.taskName.ifBlank { "Nenhuma tarefa em execução" }, fontWeight = FontWeight.Medium)
            Text("Estado: ${status.state.name} · ${status.step}", fontSize = 12.sp)
            if (status.total > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { status.progress.toFloat() / status.total },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${status.progress} de ${status.total}", fontSize = 12.sp)
            }
            if (status.lastError.isNotBlank()) {
                Text(status.lastError, color = MaterialTheme.colorScheme.tertiary, fontSize = 12.sp)
            }
        }
        CardBox("Resumo") {
            Text("Tarefas salvas: ${vm.tasks.collectAsState().value.size}", fontSize = 13.sp)
            Text("Execuções no histórico: ${history.size}", fontSize = 13.sp)
            Text("Última ação: ${vm.lastAction.collectAsState().value.ifBlank { "—" }}", fontSize = 12.sp)
        }
    }
}

@Composable
fun StatusRow(label: String, value: String, ok: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp)
        Text(value, fontSize = 13.sp, color = if (ok) Color(0xFF34D399) else Color(0xFFF87171), fontWeight = FontWeight.Medium)
    }
}

@Composable
fun VisionScreen(vm: AppViewModel) {
    val screen by vm.screen.collectAsState()
    val elements by vm.elements.collectAsState()
    val events by vm.eventCount.collectAsState()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Leitura da interface") {
            Text("Tela reconhecida: ${screen.label}", fontWeight = FontWeight.Medium)
            Text("Eventos recebidos: $events", fontSize = 12.sp)
            Text("Elementos visíveis: ${elements.size}", fontSize = 12.sp)
        }
        CardBox("Elementos identificados") {
            if (elements.isEmpty()) Text("Abra o Instagram para o motor ler a tela.", fontSize = 12.sp)
            elements.take(40).forEach { e ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(e.label.take(40), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text(
                        buildString {
                            if (e.clickable) append("clicável ")
                            if (e.editable) append("editável")
                        },
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(vm: AppViewModel, status: RunStatus) {
    val tasks by vm.tasks.collectAsState()
    var kind by remember { mutableStateOf(TaskKind.OPEN_HOME) }
    var name by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var quantity by remember { mutableStateOf("1") }
    var interval by remember { mutableStateOf("15") }
    var expanded by remember { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Nova tarefa") {
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                OutlinedTextField(
                    value = kind.label, onValueChange = {}, readOnly = true,
                    label = { Text("Tipo de tarefa") },
                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    TaskKind.entries.forEach { k ->
                        DropdownMenuItem(text = { Text(k.label) }, onClick = { kind = k; expanded = false })
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(name, { name = it }, label = { Text("Nome da tarefa") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(target, { target = it }, label = { Text("Usuário-alvo (@)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(message, { message = it }, label = { Text("Mensagem / comentário") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(quantity, { quantity = it.filter(Char::isDigit) }, label = { Text("Qtd") }, modifier = Modifier.weight(1f))
                OutlinedTextField(interval, { interval = it.filter(Char::isDigit) }, label = { Text("Intervalo (s)") }, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                vm.addTask(kind, name, target, message, quantity.toIntOrNull() ?: 1, interval.toIntOrNull() ?: 15)
                name = ""; target = ""; message = ""
            }, modifier = Modifier.fillMaxWidth()) { Text("Salvar tarefa") }
        }

        CardBox("Painel de execução") {
            Text(status.taskName.ifBlank { "Nenhuma tarefa ativa" }, fontWeight = FontWeight.Medium)
            Text("${status.state.name} · ${status.step}", fontSize = 12.sp)
            Text("Tela: ${status.lastScreen.ifBlank { "—" }} · Ação: ${status.action.ifBlank { "—" }}", fontSize = 11.sp)
            if (status.total > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { status.progress.toFloat() / status.total }, modifier = Modifier.fillMaxWidth())
                Text("${status.progress}/${status.total} · tentativas: ${status.attempts}", fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { vm.pause() }, enabled = status.state == RunState.RUNNING) { Text("Pausar") }
                Button(onClick = { vm.resume() }, enabled = status.state == RunState.PAUSED) { Text("Continuar") }
                OutlinedButton(onClick = { vm.stop() }, enabled = status.state == RunState.RUNNING || status.state == RunState.PAUSED) { Text("Parar") }
            }
        }

        CardBox("Tarefas salvas") {
            if (tasks.isEmpty()) Text("Nenhuma tarefa salva.", fontSize = 12.sp)
            tasks.forEach { t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text("${t.kind.label} · ${t.quantity}x · ${t.intervalSeconds}s", fontSize = 11.sp)
                    }
                    IconButton(onClick = { vm.startTask(t) }) { Icon(Icons.Filled.PlayArrow, "Iniciar") }
                    IconButton(onClick = { vm.deleteTask(t.id) }) { Icon(Icons.Filled.Delete, "Excluir") }
                }
            }
        }
    }
}

@Composable
fun MessagesScreen(vm: AppViewModel) {
    val templates by vm.templates.collectAsState()
    var name by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Novo modelo de mensagem") {
            OutlinedTextField(name, { name = it }, label = { Text("Nome") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(body, { body = it }, label = { Text("Texto da mensagem") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { if (body.isNotBlank()) { vm.addTemplate(name.ifBlank { "Modelo" }, body); name = ""; body = "" } }, modifier = Modifier.fillMaxWidth()) {
                Text("Salvar modelo")
            }
        }
        CardBox("Modelos salvos") {
            if (templates.isEmpty()) Text("Nenhum modelo salvo.", fontSize = 12.sp)
            templates.forEach { t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t.name, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text(t.body, fontSize = 11.sp)
                    }
                    IconButton(onClick = { vm.deleteTemplate(t.id) }) { Icon(Icons.Filled.Delete, "Excluir") }
                }
            }
        }
    }
}

@Composable
fun ReplyScreen(vm: AppViewModel) {
    val kb by vm.kb.collectAsState()
    var incoming by remember { mutableStateOf("") }
    var suggestion by remember { mutableStateOf<ReplySuggestion?>(null) }
    var appName by remember(kb) { mutableStateOf(kb.appName) }
    var features by remember(kb) { mutableStateOf(kb.features) }
    var bioLink by remember(kb) { mutableStateOf(kb.bioLink) }
    var downloadLink by remember(kb) { mutableStateOf(kb.downloadLink) }
    var install by remember(kb) { mutableStateOf(kb.installInstructions) }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Mensagem recebida (teste de sugestão)") {
            OutlinedTextField(incoming, { incoming = it }, label = { Text("Mensagem do seguidor") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { suggestion = SmartReplyEngine.suggest(incoming, kb) }, modifier = Modifier.fillMaxWidth()) {
                Text("Sugerir resposta")
            }
            suggestion?.let { s ->
                Spacer(Modifier.height(10.dp))
                Text("Intenção: ${s.intent.label} · confiança ${s.confidence}%", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                if (s.needsHuman) Text("⚠ Recomendado atendimento humano", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.height(4.dp))
                Text(s.reply, fontSize = 13.sp)
            }
        }
        CardBox("Base de conhecimento") {
            OutlinedTextField(appName, { appName = it }, label = { Text("Nome do app") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(features, { features = it }, label = { Text("Funcionalidades") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(bioLink, { bioLink = it }, label = { Text("Link da bio") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(downloadLink, { downloadLink = it }, label = { Text("Link de download") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(install, { install = it }, label = { Text("Instruções de instalação") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                vm.saveKnowledge(kb.copy(appName = appName, features = features, bioLink = bioLink, downloadLink = downloadLink, installInstructions = install))
            }, modifier = Modifier.fillMaxWidth()) { Text("Salvar base") }
        }
    }
}

@Composable
fun MarketingScreen(vm: AppViewModel) {
    val kb by vm.kb.collectAsState()
    var caption by remember { mutableStateOf("🎬 Confira esse filme no MovieFlix! Acesse nosso aplicativo pelo link da bio.") }
    val hashtags = remember(caption) { SmartReplyEngine.suggestHashtags(caption) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Material promocional") {
            OutlinedTextField(caption, { caption = it }, label = { Text("Legenda") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            Spacer(Modifier.height(6.dp))
            Text("Hashtags sugeridas:", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            Text(hashtags.joinToString(" "), fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Text("Link: ${kb.downloadLink.ifBlank { kb.bioLink.ifBlank { "configure na aba Smart Reply" } }}", fontSize = 12.sp)
        }
        CardBox("Modelos de divulgação") {
            val templates by vm.templates.collectAsState()
            if (templates.isEmpty()) Text("Salve modelos na aba Mensagens para reutilizar aqui.", fontSize = 12.sp)
            templates.forEach { t -> Text("• ${t.name}: ${t.body}", fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }
}

@Composable
fun ContentScreen(vm: AppViewModel) {
    val drafts by vm.drafts.collectAsState()
    var title by remember { mutableStateOf("") }
    var caption by remember { mutableStateOf("") }
    var hashtags by remember { mutableStateOf("") }
    var videoUri by remember { mutableStateOf("") }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Novo rascunho de Reel") {
            OutlinedTextField(title, { title = it }, label = { Text("Título") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(caption, { caption = it }, label = { Text("Legenda") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            OutlinedTextField(hashtags, { hashtags = it }, label = { Text("Hashtags") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(videoUri, { videoUri = it }, label = { Text("URI do vídeo (galeria)") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (caption.isNotBlank() || title.isNotBlank()) {
                    vm.addDraft(title, caption, hashtags, videoUri); title = ""; caption = ""; hashtags = ""; videoUri = ""
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Salvar rascunho") }
        }
        CardBox("Rascunhos") {
            if (drafts.isEmpty()) Text("Nenhum rascunho salvo.", fontSize = 12.sp)
            drafts.forEach { d ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.title.ifBlank { "Sem título" }, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                        Text(d.caption, fontSize = 11.sp)
                        if (d.hashtags.isNotBlank()) Text(d.hashtags, fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { vm.deleteDraft(d.id) }) { Icon(Icons.Filled.Delete, "Excluir") }
                }
            }
        }
    }
}

@Composable
fun ContactsScreen(vm: AppViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Contatos") {
            Text("O Smart Bot AI trabalha com os contatos que você digitar como alvo nas tarefas (usuário @ do Instagram). A importação de contatos do aparelho não é usada por este app.", fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            val tasks by vm.tasks.collectAsState()
            val targets = tasks.map { it.target }.filter { it.isNotBlank() }.distinct()
            if (targets.isEmpty()) Text("Nenhum alvo salvo nas tarefas.", fontSize = 12.sp)
            targets.forEach { t -> Text("• @${t.removePrefix("@")}", fontSize = 13.sp, modifier = Modifier.padding(vertical = 2.dp)) }
        }
    }
}

@Composable
fun HistoryScreen(vm: AppViewModel) {
    val history by vm.history.collectAsState()
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Histórico de execuções") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.refreshHistory() }) { Text("Atualizar") }
                OutlinedButton(onClick = { vm.clearHistory() }) { Text("Apagar histórico") }
            }
            Spacer(Modifier.height(8.dp))
            if (history.isEmpty()) Text("Nenhuma execução registrada.", fontSize = 12.sp)
            history.forEach { h ->
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text("${h.taskName} · ${h.status}", fontWeight = FontWeight.Medium, fontSize = 13.sp)
                    Text("${fmt.format(Date(h.at))} · ${h.detail}", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        CardBox("Permissões e privacidade") {
            Text("• O app lê apenas textos e elementos visíveis da tela do Instagram.", fontSize = 12.sp)
            Text("• Não pede senha, não lê cookies nem sessão interna.", fontSize = 12.sp)
            Text("• Todos os dados ficam no aparelho.", fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            Button(onClick = { vm.openAccessibility() }, modifier = Modifier.fillMaxWidth()) { Text("Abrir configurações de acessibilidade") }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = { vm.openInstagram() }, modifier = Modifier.fillMaxWidth()) { Text("Abrir Instagram") }
        }
        CardBox("Sobre") {
            Text("Smart Bot AI Instagram 1.0.1", fontWeight = FontWeight.Medium)
            Text("Agente de automação visual para Android com Smart Vision Engine, central de tarefas, Smart Reply AI e módulos de conteúdo.", fontSize = 12.sp)
        }
    }
}
