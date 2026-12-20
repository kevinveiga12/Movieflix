package run.velixir.reelsai.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import run.velixir.reelsai.data.ReelItem
import run.velixir.reelsai.data.ReelQueue
import run.velixir.reelsai.data.ReelSettings
import run.velixir.reelsai.data.ReelStatus
import run.velixir.reelsai.data.Store
import run.velixir.reelsai.data.stats
import run.velixir.reelsai.service.AutomationService
import run.velixir.reelsai.service.AutomationState
import run.velixir.reelsai.service.OverlayService
import run.velixir.reelsai.service.ReelsAccessibilityService

private val Purple = Color(0xFF7C3AED)
private val Red = Color(0xFFE50914)
private val Bg = Color(0xFF0A0710)
private val Card = Color(0xFF15101F)
private val Muted = Color(0xFF9A93AD)

@Composable
fun ReelsScreen(
    onPickVideos: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenInstagram: () -> Unit,
    onSaveSettings: (ReelSettings) -> Unit,
    onSaveQueue: (List<ReelItem>) -> Unit,
    onStartOverlay: () -> Unit,
    initialTab: String? = null,
) {
    val ctx = LocalContext.current
    val queue by AutomationState.queue.collectAsState()
    val settings by AutomationState.settings.collectAsState()
    val running by AutomationState.running.collectAsState()
    val paused by AutomationState.paused.collectAsState()
    val status by AutomationState.statusText.collectAsState()
    val log by AutomationState.log.collectAsState()

    var tab by remember { mutableStateOf(0) }
    var accessibilityOn by remember { mutableStateOf(false) }
    var overlayOn by remember { mutableStateOf(false) }

    LaunchedEffect(initialTab) {
        when (initialTab) {
            "queue" -> tab = 1
            "history" -> tab = 2
            "settings" -> tab = 3
            "picker" -> onPickVideos()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            accessibilityOn = isAccessibilityEnabled(ctx)
            overlayOn = Settings.canDrawOverlays(ctx)
            kotlinx.coroutines.delay(1000)
        }
    }

    Column(Modifier.fillMaxSize().background(Bg)) {
        // Header
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Purple, Red))),
                contentAlignment = Alignment.Center,
            ) { Text("IA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Reels IA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(
                    if (running) (if (paused) "Pausado" else "Automacao ativa") else "Sistema pronto",
                    color = if (running) Purple else Muted, fontSize = 12.sp,
                )
            }
        }

        // Tabs
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            listOf("Inicio", "Fila", "Historico", "Config").forEachIndexed { i, label ->
                val sel = tab == i
                Box(
                    Modifier.weight(1f).padding(4.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (sel) Purple.copy(alpha = 0.25f) else Color.Transparent)
                        .clickable { tab = i }.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (sel) Color.White else Muted, fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }

        when (tab) {
            0 -> HomeTab(
                ctx = ctx, queue = queue, settings = settings, running = running, paused = paused, status = status,
                accessibilityOn = accessibilityOn, overlayOn = overlayOn,
                onOpenAccessibility = onOpenAccessibility, onOpenOverlay = onOpenOverlay,
                onPickVideos = onPickVideos, onOpenInstagram = onOpenInstagram,
                onStartOverlay = onStartOverlay,
                onStart = {
                    if (!accessibilityOn) onOpenAccessibility()
                    else if (!overlayOn) onOpenOverlay()
                    else onStartOverlay()
                },
                onPause = { AutomationService.send(ctx, AutomationService.ACTION_PAUSE) },
                onResume = { AutomationService.send(ctx, AutomationService.ACTION_RESUME) },
                onStop = { AutomationService.send(ctx, AutomationService.ACTION_STOP) },
            )
            1 -> QueueTab(queue = queue, onPickVideos = onPickVideos, onSaveQueue = onSaveQueue)
            2 -> HistoryTab(ctx = ctx)
            3 -> SettingsTab(settings = settings, onSave = onSaveSettings, log = log)
        }
    }
}

private fun isAccessibilityEnabled(ctx: Context): Boolean {
    if (ReelsAccessibilityService.instance != null) return true
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    return enabled.contains(ctx.packageName)
}

@Composable
private fun HomeTab(
    ctx: Context, queue: List<ReelItem>, settings: ReelSettings, running: Boolean, paused: Boolean, status: String,
    accessibilityOn: Boolean, overlayOn: Boolean,
    onOpenAccessibility: () -> Unit, onOpenOverlay: () -> Unit,
    onPickVideos: () -> Unit, onOpenInstagram: () -> Unit, onStartOverlay: () -> Unit,
    onStart: () -> Unit, onPause: () -> Unit, onResume: () -> Unit, onStop: () -> Unit,
) {
    val st = queue.stats()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Permissoes
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PermChip("Acessibilidade", accessibilityOn, Modifier.weight(1f), onOpenAccessibility)
            PermChip("Sobrepor", overlayOn, Modifier.weight(1f), onOpenOverlay)
        }
        Spacer(Modifier.height(18.dp))

        // Botao gigante INICIAR
        Box(
            Modifier.size(190.dp).clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(
                            if (running) Red else Purple,
                            if (running) Color(0xFF7C3AED) else Color(0xFF3B1D6E),
                        ),
                    ),
                )
                .border(3.dp, if (running) Red else Purple, CircleShape)
                .clickable { if (running) onPause() else onStart() },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(44.dp))
                Text(
                    if (running) (if (paused) "RETOMAR" else "PAUSAR") else "INICIAR",
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp,
                )
                Text(
                    if (running) status else "Ativar menu flutuante",
                    color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        Spacer(Modifier.height(18.dp))

        // Stats
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard("Fila", st.total.toString(), Modifier.weight(1f))
            StatCard("Publicados", st.published.toString(), Modifier.weight(1f), Color(0xFF22C55E))
            StatCard("Pendentes", st.pending.toString(), Modifier.weight(1f), Purple)
            StatCard("Erros", st.errors.toString(), Modifier.weight(1f), Red)
        }
        Spacer(Modifier.height(12.dp))
        val captionOk = settings.defaultCaption.isNotBlank() || queue.any { it.caption.isNotBlank() }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (captionOk) Color(0xFF12301F) else Color(0xFF2A1220))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (captionOk) Color(0xFF22C55E) else Red))
            Spacer(Modifier.width(8.dp))
            Text(
                if (captionOk) "Legenda configurada" else "Legenda vazia \u2014 configure em Config",
                color = Color.White, fontSize = 12.sp,
            )
        }
        Spacer(Modifier.height(12.dp))

        Button(
            onClick = onPickVideos,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Purple),
        ) { Text("Selecionar videos", fontWeight = FontWeight.Bold) }

        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenInstagram, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Text("Abrir Instagram", color = Color.White)
            }
            OutlinedButton(onClick = onStartOverlay, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Text("Menu flutuante", color = Color.White)
            }
        }
        if (running) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (paused) {
                    Button(onClick = onResume, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Purple)) { Text("Retomar") }
                } else {
                    Button(onClick = onPause, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B1D6E))) { Text("Pausar") }
                }
                Button(onClick = onStop, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Parar") }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun PermChip(label: String, ok: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (ok) Color(0xFF12301F) else Color(0xFF2A1220))
            .border(1.dp, if (ok) Color(0xFF22C55E) else Red, RoundedCornerShape(12.dp))
            .clickable { onClick() }.padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (ok) Color(0xFF22C55E) else Red))
        Spacer(Modifier.width(6.dp))
        Text("$label: ${if (ok) "OK" else "ativar"}", color = Color.White, fontSize = 12.sp)
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier, accent: Color = Color.White) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Card).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = accent, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Text(label, color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun QueueTab(queue: List<ReelItem>, onPickVideos: () -> Unit, onSaveQueue: (List<ReelItem>) -> Unit) {
    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Fila (${queue.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.weight(1f))
            Button(onClick = onPickVideos, shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Purple)) { Text("Adicionar") }
        }
        Spacer(Modifier.height(10.dp))
        if (queue.isEmpty()) {
            Text("Nenhum video na fila. Toque em Adicionar para escolher videos da galeria.",
                color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 30.dp))
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(queue) { i, item ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}", color = Purple, fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, color = Color.White, fontSize = 13.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(statusLabel(item.status), color = statusColor(item.status), fontSize = 11.sp)
                            if (!item.error.isNullOrBlank()) {
                                Text(item.error, color = Red, fontSize = 10.sp, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = {
                            onSaveQueue(queue.filterIndexed { idx, _ -> idx != i })
                        }) { Icon(Icons.Default.Delete, "Remover", tint = Muted) }
                    }
                }
            }
        }
    }
}

private fun statusLabel(s: ReelStatus): String = when (s) {
    ReelStatus.QUEUED -> "Na fila"
    ReelStatus.PREPARING -> "Preparando"
    ReelStatus.SELECTED -> "Selecionado"
    ReelStatus.EDITING -> "Editando"
    ReelStatus.CAPTION_INSERTED -> "Legenda inserida"
    ReelStatus.READY_TO_PUBLISH -> "Pronto para publicar"
    ReelStatus.PUBLISHING -> "Publicando"
    ReelStatus.PUBLISHED -> "Publicado"
    ReelStatus.PAUSED -> "Pausado"
    ReelStatus.ERROR -> "Erro"
    ReelStatus.SKIPPED -> "Ignorado"
    ReelStatus.UNCERTAIN -> "Incerto"
}

private fun statusColor(s: ReelStatus): Color = when (s) {
    ReelStatus.PUBLISHED -> Color(0xFF22C55E)
    ReelStatus.ERROR, ReelStatus.UNCERTAIN -> Red
    ReelStatus.PUBLISHING, ReelStatus.READY_TO_PUBLISH -> Purple
    ReelStatus.PAUSED -> Color(0xFFF59E0B)
    else -> Muted
}

@Composable
private fun HistoryTab(ctx: Context) {
    val history = remember { Store.loadHistory(ctx) }
    Column(Modifier.fillMaxSize().padding(14.dp)) {
        Text("Historico (${history.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(10.dp))
        if (history.isEmpty()) {
            Text("Nenhuma publicacao registrada ainda.", color = Muted, fontSize = 13.sp)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(history) { _, item ->
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).padding(12.dp)) {
                        Text(item.name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale("pt", "BR"))
                                .format(java.util.Date(item.publishedAtMs)),
                            color = Muted, fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(settings: ReelSettings, onSave: (ReelSettings) -> Unit, log: List<String>) {
    var interval by remember(settings) { mutableStateOf(settings.intervalSeconds.toString()) }
    var speed by remember(settings) { mutableStateOf(settings.speed) }
    var defaultCaption by remember(settings) { mutableStateOf(settings.defaultCaption) }
    var pauseUnknown by remember(settings) { mutableStateOf(settings.pauseOnUnknown) }
    var notifications by remember(settings) { mutableStateOf(settings.notifications) }
    var aiEnabled by remember(settings) { mutableStateOf(settings.aiEnabled) }
    var aiEndpoint by remember(settings) { mutableStateOf(settings.aiEndpoint) }
    var aiModel by remember(settings) { mutableStateOf(settings.aiModel) }
    var aiApiKey by remember(settings) { mutableStateOf(settings.aiApiKey) }
    var aiVision by remember(settings) { mutableStateOf(settings.aiVision) }
    var savedMsg by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Configuracoes", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = interval, onValueChange = { interval = it.filter { c -> c.isDigit() } },
            label = { Text("Intervalo entre publicacoes (segundos)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Spacer(Modifier.height(10.dp))

        Text("Velocidade da automacao", color = Muted, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Cautelosa", "Normal", "Rapida").forEachIndexed { i, label ->
                val sel = speed == i
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (sel) Purple else Card)
                        .clickable { speed = i }.padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(label, color = Color.White, fontSize = 12.sp) }
            }
        }
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = defaultCaption, onValueChange = { defaultCaption = it },
            label = { Text("Legenda padrao") },
            modifier = Modifier.fillMaxWidth(), minLines = 2,
        )
        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Pausar em tela desconhecida", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = pauseUnknown, onCheckedChange = { pauseUnknown = it })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Notificacoes de progresso", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = notifications, onCheckedChange = { notifications = it })
        }
        Spacer(Modifier.height(12.dp))

        Text("Cerebro de IA (opcional)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.height(4.dp))
        Text("Sem chave, o cerebro local por regras assume. A chave fica apenas neste aparelho.",
            color = Muted, fontSize = 11.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Usar modelo de IA", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = aiEnabled, onCheckedChange = { aiEnabled = it })
        }
        OutlinedTextField(
            value = aiEndpoint, onValueChange = { aiEndpoint = it },
            label = { Text("Endpoint (Chat Completions)") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = aiModel, onValueChange = { aiModel = it },
            label = { Text("Modelo") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = aiApiKey, onValueChange = { aiApiKey = it },
            label = { Text("Chave da API") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Enviar captura de tela (visao)", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = aiVision, onCheckedChange = { aiVision = it })
        }
        Text("Ultimo status da IA: ${run.velixir.reelsai.brain.AiClient.lastStatus}", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))

        Button(
            onClick = {
                onSave(
                    settings.copy(
                        intervalSeconds = interval.toIntOrNull()?.coerceIn(5, 3600) ?: 45,
                        speed = speed,
                        defaultCaption = defaultCaption,
                        pauseOnUnknown = pauseUnknown,
                        notifications = notifications,
                        aiEnabled = aiEnabled,
                        aiEndpoint = aiEndpoint.trim(),
                        aiModel = aiModel.trim(),
                        aiApiKey = aiApiKey.trim(),
                        aiVision = aiVision,
                    ),
                )
                savedMsg = if (defaultCaption.isBlank()) "Salvo. Atencao: legenda padrao vazia."
                else "Configuracoes salvas. Legenda padrao ativa."
            },
            modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Purple),
        ) { Text("Salvar configuracoes", fontWeight = FontWeight.Bold) }
        if (savedMsg.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(savedMsg, color = Color(0xFF22C55E), fontSize = 12.sp)
        }

        Spacer(Modifier.height(20.dp))
        Text("Diagnostico", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.height(6.dp))
        if (log.isEmpty()) Text("Sem eventos.", color = Muted, fontSize = 11.sp)
        log.forEach { line ->
            Text(line, color = Muted, fontSize = 10.sp, modifier = Modifier.padding(vertical = 1.dp))
        }
        Spacer(Modifier.height(20.dp))
    }
}
