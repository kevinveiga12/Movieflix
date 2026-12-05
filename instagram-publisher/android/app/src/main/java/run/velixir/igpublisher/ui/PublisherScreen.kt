package run.velixir.igpublisher.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import run.velixir.igpublisher.AppViewModel
import run.velixir.igpublisher.data.ItemStatus
import run.velixir.igpublisher.data.QueueItem
import run.velixir.igpublisher.data.summary

/**
 * ── TELA DO PUBLICADOR ───────────────────────────────────────────────────────
 *
 * Três estados, na ordem em que a usuária os vive:
 *
 *   1. SEM SESSÃO  → botão de login + explicação do que é preciso;
 *   2. COM SESSÃO  → galeria, seleção múltipla, legenda e "Publicar";
 *   3. FILA ATIVA  → progresso item por item, resultado de cada um, retry.
 *
 * A tela não decide nada sobre a fila: ela lê o estado do ViewModel e desenha.
 * Toda a regra (ordem, retry, não repetir publicado) está em `PublishQueue`.
 */
@Composable
fun PublisherScreen(vm: AppViewModel, onLogin: () -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val running by vm.running.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0B0F))
            .padding(16.dp),
    ) {
        Text(
            "Publicador em Lote",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        Text(
            "Instagram · Reels",
            fontSize = 13.sp,
            color = Color(0xFF9A9AA8),
            modifier = Modifier.padding(bottom = 12.dp),
        )

        message?.let {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1A22)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(it, color = Color(0xFFFFB4C8), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.clearMessage() }) { Text("OK") }
                }
            }
        }

        if (session == null) {
            LoginPanel(onLogin)
        } else {
            SessionHeader(
                username = session!!.username.ifBlank { session!!.igUserId },
                onLogout = { vm.logout() },
            )
            Spacer(Modifier.height(12.dp))
            if (queue.isEmpty()) {
                GalleryPanel(vm)
            } else {
                QueuePanel(vm, queue, running)
            }
        }
    }
}

@Composable
private fun LoginPanel(onLogin: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF15151C))) {
            Column(Modifier.padding(16.dp)) {
                Text("Entre com sua conta do Instagram", color = Color.White, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "O login é feito na tela oficial do Meta — o app nunca vê sua senha. " +
                        "É preciso uma conta profissional (Business ou Creator) vinculada a uma página do Facebook.",
                    color = Color(0xFF9A9AA8),
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onLogin,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C)),
                ) {
                    Text("Entrar com Instagram")
                }
            }
        }
    }
}

@Composable
private fun SessionHeader(username: String, onLogout: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("@$username", color = Color(0xFF7BE0A8), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        TextButton(onClick = onLogout) { Text("Sair", color = Color(0xFF9A9AA8)) }
    }
}

@Composable
private fun GalleryPanel(vm: AppViewModel) {
    val context = LocalContext.current
    val videos by vm.videos.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val caption by vm.caption.collectAsStateWithLifecycle()
    val loading by vm.loadingGallery.collectAsStateWithLifecycle()

    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_VIDEO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) vm.loadGallery() }

    LaunchedEffect(Unit) {
        val ok = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (ok) vm.loadGallery() else permLauncher.launch(permission)
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            if (selected.isEmpty()) "Escolha os vídeos" else "${selected.size} selecionado(s)",
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
        )
        Spacer(Modifier.height(8.dp))

        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color(0xFFE1306C))
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(videos, key = { it.uri }) { v ->
                val isSel = v.uri in selected
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) Color(0xFF2A1A22) else Color(0xFF15151C))
                        .border(
                            width = if (isSel) 1.dp else 0.dp,
                            color = if (isSel) Color(0xFFE1306C) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { vm.toggleSelect(v.uri) }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = if (isSel) Color(0xFFE1306C) else Color(0xFF6A6A78),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.displayName, color = Color.White, fontSize = 13.sp, maxLines = 1)
                        Text(
                            "${formatDuration(v.durationMs)} · ${formatSize(v.sizeBytes)}",
                            color = Color(0xFF9A9AA8),
                            fontSize = 11.sp,
                        )
                    }
                    if (isSel) {
                        Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFFE1306C))
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = caption,
            onValueChange = vm::setCaption,
            label = { Text("Legenda (igual para todos os posts)") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { vm.buildQueue() },
            enabled = selected.isNotEmpty() && caption.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C)),
        ) {
            Text("Montar fila (${selected.size})")
        }
    }
}

@Composable
private fun QueuePanel(vm: AppViewModel, queue: List<QueueItem>, running: Boolean) {
    val s = queue.summary()

    Column(Modifier.fillMaxSize()) {
        // Resumo: quantos publicados, qual está enviando, quantos faltam.
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF15151C))) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    "${s.published} de ${s.total} publicados",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { if (s.total == 0) 0f else s.done.toFloat() / s.total },
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFFE1306C),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    when {
                        s.finished && s.failed == 0 -> "Fila concluída."
                        s.finished -> "Concluída com ${s.failed} falha(s)."
                        s.currentIndex >= 0 -> "Enviando: ${queue[s.currentIndex].video.displayName}"
                        else -> "Aguardando…"
                    },
                    color = Color(0xFF9A9AA8),
                    fontSize = 12.sp,
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(queue) { item ->
                QueueRow(item)
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!running && s.pending > 0) {
                Button(
                    onClick = { vm.startPublishing() },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C)),
                ) { Text("Publicar fila") }
            }
            if (!running && s.failed > 0) {
                OutlinedButton(onClick = { vm.retryFailed() }, modifier = Modifier.weight(1f)) {
                    Text("Tentar ${s.failed} que falhou")
                }
            }
            if (!running && s.finished) {
                OutlinedButton(onClick = { vm.resetQueue() }, modifier = Modifier.weight(1f)) {
                    Text("Nova fila")
                }
            }
        }
    }
}

@Composable
private fun QueueRow(item: QueueItem) {
    val (label, color) = when (item.status) {
        ItemStatus.PENDING -> "Na fila" to Color(0xFF9A9AA8)
        ItemStatus.UPLOADING -> "Enviando ${item.progress}%" to Color(0xFFF58529)
        ItemStatus.PROCESSING -> "Processando…" to Color(0xFFF58529)
        ItemStatus.PUBLISHED -> "Publicado" to Color(0xFF7BE0A8)
        ItemStatus.FAILED -> "Falhou" to Color(0xFFFF6B6B)
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF15151C))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (item.status) {
                ItemStatus.PUBLISHED -> Icon(Icons.Filled.CheckCircle, null, tint = color)
                ItemStatus.FAILED -> Icon(Icons.Filled.Error, null, tint = color)
                else -> Icon(Icons.Filled.PlayArrow, null, tint = color)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                item.video.displayName,
                color = Color.White,
                fontSize = 13.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
        if (item.status == ItemStatus.UPLOADING && item.progress in 0..100) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { item.progress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = Color(0xFFF58529),
            )
        }
        item.error?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = Color(0xFFFF9A9A), fontSize = 11.sp)
        }
    }
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return "—"
    val totalSec = ms / 1000
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

private fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "—"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "%.1f MB".format(bytes / 1048576.0)
}
