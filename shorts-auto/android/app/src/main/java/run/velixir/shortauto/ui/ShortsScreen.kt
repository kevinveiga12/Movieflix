package run.velixir.shortauto.ui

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import run.velixir.shortauto.AppViewModel
import run.velixir.shortauto.data.ItemStatus
import run.velixir.shortauto.data.PublishSettings
import run.velixir.shortauto.data.QueueItem
import run.velixir.shortauto.data.summary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg = Color(0xFF0B0B0F)
private val Card = Color(0xFF15151C)
private val Accent = Color(0xFFE50914)
private val Muted = Color(0xFF9A9AA8)

@Composable
fun ShortsScreen(vm: AppViewModel, onLogin: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    val session by vm.session.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val running by vm.running.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(Bg)) {
        // Header
        Row(
            Modifier.fillMaxWidth().padding(16.dp, 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("MovieFlix", color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text(" Shorts Auto", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }

        // Tabs
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            listOf("Inicio", "Fila", "Historico", "Config").forEachIndexed { i, label ->
                val active = tab == i
                Text(
                    label,
                    color = if (active) Color.White else Muted,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { tab = i }
                        .padding(vertical = 10.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        Divider(color = Color(0xFF22222C))

        message?.let {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1A1C)),
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, color = Color(0xFFFFB4B4), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.clearMessage() }) { Text("OK") }
                }
            }
        }

        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> HomeTab(vm, session, queue, running, paused, onLogin)
                1 -> QueueTab(vm, queue, running, paused)
                2 -> HistoryTab(vm)
                else -> SettingsTab(vm)
            }
        }
    }
}

@Composable
private fun HomeTab(
    vm: AppViewModel,
    session: run.velixir.shortauto.data.GoogleSession?,
    queue: List<QueueItem>,
    running: Boolean,
    paused: Boolean,
    onLogin: () -> Unit,
) {
    val context = LocalContext.current
    val videos by vm.videos.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val loading by vm.loadingGallery.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.loadGallery()
    }

    // Seletor nativo de videos do Android (ACTION_OPEN_DOCUMENT, selecao multipla sem limite).
    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val data = result.data
            val uris = ArrayList<android.net.Uri>()
            val clip = data?.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let { uris.add(it) }
                }
            } else {
                data?.data?.let { uris.add(it) }
            }
            vm.addPickedVideos(uris)
        }
    }

    fun openPicker() {
        val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
            type = "video/*"
            putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            )
        }
        try {
            pickerLauncher.launch(intent)
        } catch (e: Exception) {
            vm.onLoginError("Nao foi possivel abrir o seletor de videos: ${e.message}")
        }
    }

    fun requestGallery() {
        openPicker()
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        // Conta / canal
        Card(colors = CardDefaults.cardColors(containerColor = Card), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                if (session == null) {
                    Text("YouTube nao conectado", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(
                        "Conecte sua conta Google uma unica vez. O login e feito na pagina oficial do Google.",
                        color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    )
                    Button(
                        onClick = onLogin,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Conectar YouTube") }
                } else {
                    Text("Canal conectado", color = Muted, fontSize = 12.sp)
                    Text(session.channelTitle, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("ID: ${session.channelId}", color = Muted, fontSize = 11.sp)
                    Row(Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = onLogin) { Text("Trocar conta") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { vm.logout() }) { Text("Desconectar") }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Resumo da fila
        val s = queue.summary()
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Na fila", s.total.toString(), Modifier.weight(1f))
            StatCard("Publicados", s.published.toString(), Modifier.weight(1f), Color(0xFF4CAF50))
            StatCard("Pendentes", s.pending.toString(), Modifier.weight(1f), Color(0xFFFFC107))
            StatCard("Erros", s.failed.toString(), Modifier.weight(1f), Color(0xFFF44336))
        }

        Spacer(Modifier.height(12.dp))

        if (queue.isNotEmpty()) {
            val progress = if (s.total > 0) s.done.toFloat() / s.total else 0f
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = Accent,
                trackColor = Color(0xFF22222C),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    Button(
                        onClick = { vm.startPublishing() },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                        modifier = Modifier.weight(1f),
                    ) { Text("Iniciar publicacao") }
                } else if (paused) {
                    Button(
                        onClick = { vm.resume() },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                        modifier = Modifier.weight(1f),
                    ) { Text("Continuar") }
                } else {
                    Button(
                        onClick = { vm.pause() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333340)),
                        modifier = Modifier.weight(1f),
                    ) { Text("Pausar") }
                }
                if (running) {
                    OutlinedButton(onClick = { vm.cancel() }) { Text("Cancelar") }
                } else {
                    OutlinedButton(onClick = { vm.resetQueue() }) { Text("Limpar") }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Galeria
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Videos da galeria", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { openPicker() }) { Text(if (videos.isEmpty()) "Carregar videos" else "Adicionar videos") }
        }
        if (videos.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selecionado(s)", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.selectAll() }) { Text("Todos") }
                TextButton(onClick = { vm.clearSelection() }) { Text("Nenhum") }
            }
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
        } else if (videos.isEmpty()) {
            Text(
                "Toque em Carregar videos para abrir o seletor do Android e escolher varios videos.",
                color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp),
            )
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(videos, key = { it.uri }) { v ->
                    val isSel = v.uri in selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { vm.toggleSelect(v.uri) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = isSel,
                            onCheckedChange = { vm.toggleSelect(v.uri) },
                            colors = CheckboxDefaults.colors(checkedColor = Accent),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(v.displayName, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${formatDuration(v.durationMs)} · ${formatSize(v.sizeBytes)}",
                                color = Muted, fontSize = 11.sp,
                            )
                        }
                    }
                }
            }
            Button(
                onClick = { vm.buildQueue() },
                enabled = selected.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) { Text("Montar fila (${selected.size})") }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier, color: Color = Color.White) {
    Card(colors = CardDefaults.cardColors(containerColor = Card), modifier = modifier) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = color, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(label, color = Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun QueueTab(vm: AppViewModel, queue: List<QueueItem>, running: Boolean, paused: Boolean) {
    if (queue.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("A fila esta vazia.", color = Muted)
        }
        return
    }
    val s = queue.summary()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!running) {
                Button(
                    onClick = { vm.startPublishing() },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    modifier = Modifier.weight(1f),
                ) { Text("Iniciar") }
            } else if (paused) {
                Button(
                    onClick = { vm.resume() },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    modifier = Modifier.weight(1f),
                ) { Text("Continuar") }
            } else {
                Button(
                    onClick = { vm.pause() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF333340)),
                    modifier = Modifier.weight(1f),
                ) { Text("Pausar") }
            }
            if (running) {
                OutlinedButton(onClick = { vm.cancel() }) { Text("Cancelar") }
            } else {
                OutlinedButton(onClick = { vm.retryFailed() }, enabled = s.failed > 0) { Text("Repetir erros") }
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(queue) { i, item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Card),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${i + 1}. ${item.video.displayName}",
                                color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            StatusBadge(item.status)
                        }
                        Text(
                            "${formatDuration(item.video.durationMs)} · ${formatSize(item.video.sizeBytes)}",
                            color = Muted, fontSize = 11.sp,
                        )
                        if (item.status == ItemStatus.UPLOADING) {
                            LinearProgressIndicator(
                                progress = { (item.progress.coerceAtLeast(0)) / 100f },
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp),
                                color = Accent,
                            )
                            Text("${item.progress.coerceAtLeast(0)}%", color = Muted, fontSize = 11.sp)
                        }
                        item.error?.let {
                            Text(it, color = Color(0xFFFF8A80), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                        item.videoId?.let {
                            Text("Video ID: $it", color = Color(0xFF81C784), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(status: ItemStatus) {
    val (label, color) = when (status) {
        ItemStatus.PENDING -> "Aguardando" to Color(0xFFFFC107)
        ItemStatus.UPLOADING -> "Enviando" to Color(0xFF64B5F6)
        ItemStatus.PUBLISHED -> "Publicado" to Color(0xFF4CAF50)
        ItemStatus.FAILED -> "Falhou" to Color(0xFFF44336)
    }
    Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun HistoryTab(vm: AppViewModel) {
    val history by vm.history.collectAsStateWithLifecycle()
    val fmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Historico de publicacoes", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (history.isNotEmpty()) TextButton(onClick = { vm.clearHistory() }) { Text("Limpar") }
        }
        if (history.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhuma publicacao ainda.", color = Muted)
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(history) { h ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Card),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(h.title, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${h.videoName} · ${fmt.format(Date(h.publishedAtMs))}", color = Muted, fontSize = 11.sp)
                            Text("youtube.com/watch?v=${h.videoId} · ${h.privacy}", color = Color(0xFF81C784), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(vm: AppViewModel) {
    val saved by vm.settings.collectAsStateWithLifecycle()
    var title by remember(saved) { mutableStateOf(saved.defaultTitle) }
    var desc by remember(saved) { mutableStateOf(saved.defaultDescription) }
    var privacy by remember(saved) { mutableStateOf(saved.privacy) }
    var interval by remember(saved) { mutableStateOf(saved.intervalSeconds.toString()) }
    var category by remember(saved) { mutableStateOf(saved.categoryId) }
    var addShorts by remember(saved) { mutableStateOf(saved.addShortsHashtag) }
    var autoStart by remember(saved) { mutableStateOf(saved.autoStart) }
    var maxQueue by remember(saved) { mutableStateOf(saved.maxPerQueue.toString()) }
    var clientId by remember(saved) { mutableStateOf(saved.googleClientId) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Titulo padrao", color = Muted, fontSize = 12.sp)
        OutlinedTextField(
            value = title, onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(), maxLines = 3,
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
        )
        Spacer(Modifier.height(10.dp))
        Text("Descricao padrao", color = Muted, fontSize = 12.sp)
        OutlinedTextField(
            value = desc, onValueChange = { desc = it },
            modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 8,
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
        )
        Spacer(Modifier.height(10.dp))
        Text("Visibilidade", color = Muted, fontSize = 12.sp)
        Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("public" to "Publico", "unlisted" to "Nao listado", "private" to "Privado").forEach { (v, label) ->
                FilterChip(
                    selected = privacy == v,
                    onClick = { privacy = v },
                    label = { Text(label) },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Intervalo (segundos)", color = Muted, fontSize = 12.sp)
                OutlinedTextField(
                    value = interval, onValueChange = { interval = it.filter { c -> c.isDigit() } },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                )
            }
            Column(Modifier.weight(1f)) {
                Text("Categoria (ID)", color = Muted, fontSize = 12.sp)
                OutlinedTextField(
                    value = category, onValueChange = { category = it.filter { c -> c.isDigit() } },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = addShorts, onCheckedChange = { addShorts = it }, colors = CheckboxDefaults.colors(checkedColor = Accent))
            Text("Adicionar #Shorts automaticamente", color = Color.White, fontSize = 13.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = autoStart, onCheckedChange = { autoStart = it }, colors = CheckboxDefaults.colors(checkedColor = Accent))
            Text("Iniciar publicacao ao montar a fila", color = Color.White, fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text("Limite de videos por fila (0 = sem limite)", color = Muted, fontSize = 12.sp)
        OutlinedTextField(
            value = maxQueue, onValueChange = { maxQueue = it.filter { c -> c.isDigit() } },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
        )
        Spacer(Modifier.height(10.dp))
        Text("Client ID OAuth do Google (tipo Aplicativo para computador)", color = Muted, fontSize = 12.sp)
        OutlinedTextField(
            value = clientId, onValueChange = { clientId = it.trim() },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("xxxxx.apps.googleusercontent.com", color = Muted) },
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
        )
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = {
                vm.saveSettings(
                    PublishSettings(
                        defaultTitle = title,
                        defaultDescription = desc,
                        privacy = privacy,
                        intervalSeconds = interval.toIntOrNull()?.coerceAtLeast(0) ?: 60,
                        categoryId = category.ifBlank { "22" },
                        addShortsHashtag = addShorts,
                        autoStart = autoStart,
                        maxPerQueue = maxQueue.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        googleClientId = clientId,
                    ),
                )
                vm.clearMessage()
                vm.onLoginError("Configuracoes salvas.")
            },
            colors = ButtonDefaults.buttonColors(containerColor = Accent),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Salvar configuracoes") }
        Spacer(Modifier.height(24.dp))
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

private fun formatSize(bytes: Long): String {
    return when {
        bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1_000_000_000.0)
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
        bytes >= 1_000 -> "%.0f KB".format(bytes / 1_000.0)
        else -> "$bytes B"
    }
}
