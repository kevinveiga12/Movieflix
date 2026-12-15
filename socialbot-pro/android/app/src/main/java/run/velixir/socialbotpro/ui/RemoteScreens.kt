package run.velixir.socialbotpro.ui

import android.content.Intent
import android.net.Uri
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
import run.velixir.socialbotpro.data.IgAccount
import run.velixir.socialbotpro.data.IgPost
import run.velixir.socialbotpro.data.RemoteAutomation
import run.velixir.socialbotpro.data.RemoteHistory
import run.velixir.socialbotpro.data.RemoteQueue
import run.velixir.socialbotpro.data.RemoteSchedule
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val RBG = Color(0xFF0B0B0F)
private val RCARD = Color(0xFF15151C)
private val RMUTED = Color(0xFF9A9AA8)
private val RACCENT = Color(0xFFE1306C)
private val ROK = Color(0xFF7BE0A8)
private val RERR = Color(0xFFFF9A9A)

@Composable
private fun RTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, color = RMUTED, fontSize = 12.sp)
    }
}

@Composable
private fun RCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = RCARD),
        shape = RoundedCornerShape(12.dp),
    ) { Column(Modifier.padding(12.dp), content = content) }
}

// ── Perfil do Instagram ──────────────────────────────────────────────────────

@Composable
fun InstagramProfileScreen(vm: AppViewModel) {
    val account by vm.igAccount.collectAsStateWithLifecycle()
    val busy by vm.igBusy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().background(RBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        RTitle("Perfil do Instagram", "Conta conectada via OAuth oficial")
        if (account == null) {
            Text("Nenhuma conta do Instagram conectada.", color = RMUTED)
            Spacer(Modifier.height(10.dp))
            Button(onClick = { vm.startInstagramOAuth() }) { Text("CONECTAR INSTAGRAM") }
            Spacer(Modifier.height(8.dp))
            Text(
                "O login acontece na página oficial da Meta. O app nunca pede a senha do Instagram.",
                color = Color(0xFF6E6E7A), fontSize = 11.sp,
            )
        } else {
            val a = account!!
            RCard {
                Text("@${a.username}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (!a.name.isNullOrBlank()) Text(a.name!!, color = RMUTED, fontSize = 13.sp)
                Text("IG User ID: ${a.igUserId}", color = RMUTED, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Conexão: ${if (a.tokenStatus == "expired") "TOKEN EXPIRADO" else "CONECTADA"}",
                    color = if (a.tokenStatus == "expired") RERR else ROK, fontSize = 12.sp,
                )
                if (a.lastSyncAt != null) Text("Última sincronização: ${a.lastSyncAt}", color = RMUTED, fontSize = 11.sp)
                if (a.lastSyncError != null) Text("Erro: ${a.lastSyncError}", color = RERR, fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileStat("Seguidores", a.followersCount?.toString() ?: "—", Modifier.weight(1f))
                ProfileStat("Seguindo", a.followsCount?.toString() ?: "—", Modifier.weight(1f))
                ProfileStat("Posts", a.mediaCount?.toString() ?: "—", Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.syncInstagram() },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) "Atualizando…" else "ATUALIZAR") }
                OutlinedButton(
                    onClick = { vm.startInstagramOAuth() },
                    modifier = Modifier.weight(1f),
                ) { Text("RECONECTAR") }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.disconnectInstagram() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Desconectar conta") }
        }
        if (message != null && messageTag == "profile") {
            Spacer(Modifier.height(10.dp))
            Text(message!!, color = ROK, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ProfileStat(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = RCARD), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(10.dp)) {
            Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(label, color = RMUTED, fontSize = 10.sp)
        }
    }
}

// ── Aba de Posts ─────────────────────────────────────────────────────────────

@Composable
fun InstagramPostsScreen(vm: AppViewModel) {
    val posts by vm.igPosts.collectAsStateWithLifecycle()
    val busy by vm.igBusy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().background(RBG).padding(16.dp)) {
        RTitle("Publicações", "${posts.size} publicações da conta conectada")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.loadPosts() }, enabled = !busy) {
                Text(if (busy) "Carregando…" else "ATUALIZAR POSTS")
            }
        }
        if (message != null && messageTag == "posts") {
            Text(message!!, color = ROK, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        if (posts.isEmpty()) {
            Text("Nenhuma publicação carregada. Conecte o Instagram e toque em ATUALIZAR POSTS.", color = RMUTED, fontSize = 12.sp)
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(posts, key = { it.id }) { p -> PostCard(p) }
            }
        }
    }
}

@Composable
private fun PostCard(p: IgPost) {
    val context = LocalContext.current
    RCard {
        Text(p.mediaType ?: "MEDIA", color = RACCENT, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        if (!p.caption.isNullOrBlank()) {
            Text(p.caption!!, color = Color.White, fontSize = 13.sp, maxLines = 4)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "${p.timestamp ?: "—"} · ❤ ${p.likeCount ?: "—"} · 💬 ${p.commentsCount ?: "—"}",
            color = RMUTED, fontSize = 11.sp,
        )
        if (!p.permalink.isNullOrBlank()) {
            TextButton(onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.permalink)))
                } catch (_: Exception) {}
            }) { Text("Abrir no Instagram") }
        }
    }
}

// ── Fila de publicação ───────────────────────────────────────────────────────

@Composable
fun PublicationQueueScreen(vm: AppViewModel) {
    val queues by vm.remoteQueues.collectAsStateWithLifecycle()
    val busy by vm.igBusy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    var showForm by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var mediaUrl by remember { mutableStateOf("") }
    var mediaType by remember { mutableStateOf("IMAGE") }
    var caption by remember { mutableStateOf("") }
    var captionMode by remember { mutableStateOf("single") }
    var bank by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(RBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        RTitle("Fila de Publicação", "Até 50 mídias · Reels, Posts e Stories")
        Button(onClick = { showForm = !showForm }) { Text(if (showForm) "Fechar" else "NOVA FILA") }
        if (showForm) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome da fila") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = mediaUrl, onValueChange = { mediaUrl = it }, label = { Text("URL HTTPS da mídia") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("IMAGE" to "Imagem", "REELS" to "Reels", "STORIES" to "Stories").forEach { (k, label) ->
                    FilterChip(selected = mediaType == k, onClick = { mediaType = k }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = captionMode == "single", onClick = { captionMode = "single" }, label = { Text("Legenda única", fontSize = 11.sp) })
                FilterChip(selected = captionMode == "varied", onClick = { captionMode = "varied" }, label = { Text("Legendas variadas", fontSize = 11.sp) })
            }
            Spacer(Modifier.height(6.dp))
            if (captionMode == "single") {
                OutlinedTextField(value = caption, onValueChange = { caption = it }, label = { Text("Legenda") }, modifier = Modifier.fillMaxWidth())
            } else {
                OutlinedTextField(value = bank, onValueChange = { bank = it }, label = { Text("Banco de legendas (uma por linha, até 10)") }, modifier = Modifier.fillMaxWidth().height(120.dp))
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (name.isNotBlank() && mediaUrl.isNotBlank()) {
                    vm.createQueue(name, mediaUrl, mediaType, captionMode, caption, bank)
                    name = ""; mediaUrl = ""; caption = ""; bank = ""; showForm = false
                }
            }) { Text("Criar fila") }
        }
        if (message != null && messageTag == "queue") {
            Spacer(Modifier.height(8.dp))
            Text(message!!, color = ROK, fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (queues.isEmpty()) {
            Text("Nenhuma fila criada.", color = RMUTED, fontSize = 12.sp)
        }
        queues.forEach { q ->
            RCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(q.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Status: ${q.status} · item ${q.currentIndex + 1}", color = RMUTED, fontSize = 11.sp)
                    }
                    IconButton(onClick = { vm.deleteQueue(q.id) }) { Icon(Icons.Filled.Delete, null, tint = RMUTED) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (q.status == "PENDING" || q.status == "PAUSED") {
                        TextButton(onClick = { vm.queueAction(q.id, if (q.status == "PAUSED") "resume" else "start") }) {
                            Text(if (q.status == "PAUSED") "RETOMAR" else "INICIAR")
                        }
                    }
                    if (q.status == "RUNNING") {
                        TextButton(onClick = { vm.queueAction(q.id, "pause") }) { Text("PAUSAR") }
                    }
                    if (q.status != "COMPLETED" && q.status != "CANCELED") {
                        TextButton(onClick = { vm.queueAction(q.id, "cancel") }) { Text("CANCELAR") }
                    }
                }
            }
        }
    }
}

// ── Automações remotas ───────────────────────────────────────────────────────

@Composable
fun RemoteAutomationsScreen(vm: AppViewModel) {
    val automations by vm.remoteAutomations.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    var showForm by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var keywords by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var privateReply by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("comment_reply") }

    Column(Modifier.fillMaxSize().background(RBG).padding(16.dp).verticalScroll(rememberScrollState())) {
        RTitle("Automações", "Palavras-chave normalizadas · API oficial")
        Text(
            "Palavras-chave ignoram acentos, maiúsculas e espaços extras. Ex.: \"Eu Quero\", \"eu quero\" e \"euquero\" casam com a mesma regra.",
            color = RMUTED, fontSize = 11.sp,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = { showForm = !showForm }) { Text(if (showForm) "Fechar" else "NOVA AUTOMAÇÃO") }
        if (showForm) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("comment_reply" to "Comentário", "auto_reply" to "Mensagem", "welcome" to "Boas-vindas").forEach { (k, label) ->
                    FilterChip(selected = type == k, onClick = { type = k }, label = { Text(label, fontSize = 11.sp) })
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = keywords, onValueChange = { keywords = it }, label = { Text("Palavras-chave (separadas por vírgula)") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = reply, onValueChange = { reply = it }, label = { Text("Resposta pública") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(value = privateReply, onValueChange = { privateReply = it }, label = { Text("Resposta privada (quando permitida)") }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Button(onClick = {
                if (name.isNotBlank()) {
                    vm.saveRemoteAutomation(null, name, type, keywords, reply, privateReply)
                    name = ""; keywords = ""; reply = ""; privateReply = ""; showForm = false
                }
            }) { Text("Salvar automação") }
        }
        if (message != null && messageTag == "automations") {
            Spacer(Modifier.height(8.dp))
            Text(message!!, color = ROK, fontSize = 12.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (automations.isEmpty()) Text("Nenhuma automação criada.", color = RMUTED, fontSize = 12.sp)
        automations.forEach { a ->
            RCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(a.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("${a.type} · palavras: ${a.keywords.ifBlank { "—" }}", color = RMUTED, fontSize = 11.sp)
                        if (a.replyText.isNotBlank()) Text("Resposta: ${a.replyText}", color = RMUTED, fontSize = 11.sp)
                    }
                    Switch(checked = a.enabled, onCheckedChange = { vm.toggleRemoteAutomation(a) })
                    IconButton(onClick = { vm.deleteRemoteAutomation(a.id) }) { Icon(Icons.Filled.Delete, null, tint = RMUTED) }
                }
            }
        }
    }
}

// ── Agendamentos remotos ─────────────────────────────────────────────────────

@Composable
fun RemoteSchedulesScreen(vm: AppViewModel) {
    val schedules by vm.remoteSchedules.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val messageTag by vm.messageTag.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")) }

    Column(Modifier.fillMaxSize().background(RBG).padding(16.dp)) {
        RTitle("Agendamentos", "${schedules.size} agendamentos")
        Button(onClick = { vm.createSchedule("Publicação agendada", System.currentTimeMillis() + 3600_000L) }) {
            Text("AGENDAR +1 HORA")
        }
        if (message != null && messageTag == "schedules") {
            Text(message!!, color = ROK, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        if (schedules.isEmpty()) Text("Nenhum agendamento.", color = RMUTED, fontSize = 12.sp)
        LazyColumn(Modifier.weight(1f)) {
            items(schedules, key = { it.id }) { s ->
                RCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, color = Color.White)
                            Text("${fmt.format(Date(s.runAt))} · ${s.status}", color = RMUTED, fontSize = 11.sp)
                        }
                        IconButton(onClick = { vm.deleteRemoteSchedule(s.id) }) { Icon(Icons.Filled.Delete, null, tint = RMUTED) }
                    }
                }
            }
        }
    }
}

// ── Histórico remoto ─────────────────────────────────────────────────────────

@Composable
fun RemoteHistoryScreen(vm: AppViewModel) {
    val history by vm.remoteHistory.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(RBG).padding(16.dp)) {
        RTitle("Histórico", "${history.size} operações reais")
        if (history.isEmpty()) Text("Nenhuma operação registrada.", color = RMUTED, fontSize = 12.sp)
        LazyColumn(Modifier.weight(1f)) {
            items(history, key = { it.id }) { h ->
                RCard {
                    Text("${h.timestamp} · @${h.account}", color = Color.White, fontSize = 12.sp)
                    Text("${h.operation} — ${h.result}${h.status?.let { " · $it" } ?: ""}", color = if (h.result == "ERRO") RERR else RMUTED, fontSize = 11.sp)
                    if (h.error != null) Text(h.error, color = RERR, fontSize = 11.sp)
                    if (h.externalId != null) Text("ID: ${h.externalId}", color = RMUTED, fontSize = 10.sp)
                }
            }
        }
    }
}
