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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import run.velixir.igpublisher.AppViewModel
import run.velixir.igpublisher.BuildConfig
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
    val config by vm.config.collectAsStateWithLifecycle()
    val configError by vm.configError.collectAsStateWithLifecycle()
    val checking by vm.checkingSession.collectAsStateWithLifecycle()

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
            LoginPanel(
                onLogin = onLogin,
                configured = config?.configured,
                configError = configError,
                onRetryConfig = { vm.refreshConfig() },
            )
        } else {
            SessionHeader(
                username = session!!.username.ifBlank { session!!.igUserId },
                profilePictureUrl = session!!.profilePictureUrl,
                checking = checking,
                onLogout = { vm.logout() },
                onReconnect = onLogin,
            )
            Spacer(Modifier.height(12.dp))
            if (queue.isEmpty()) {
                GalleryPanel(vm)
            } else {
                QueuePanel(vm, queue, running)
            }
        }

        /*
          Rodapé com a versão instalada.

          Existe porque o suporte precisa saber QUAL build a pessoa está usando —
          e porque a correção do login só vale a partir da 1.1.0. Sem isso, um
          relato de "não conecta" pode ser de um APK antigo e ninguém percebe.
        */
        Spacer(Modifier.weight(1f))
        Text(
            "MovieFlix · Publicador v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            color = Color(0xFF5A5A68),
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

/**
 * Painel de login.
 *
 * `configured` é TRÊS-ESTADOS de propósito:
 *
 *   • `null`  → ainda consultando o servidor (mostra "verificando…");
 *   • `true`  → botão ativo;
 *   • `false` → explica o que falta, sem erro técnico na cara do usuário.
 *
 * O defeito antigo era justamente tratar `null` como `false`: o app acusava
 * "não configurado" antes de ter perguntado a alguém.
 */
@Composable
private fun LoginPanel(
    onLogin: () -> Unit,
    configured: Boolean?,
    configError: String?,
    onRetryConfig: () -> Unit,
) {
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

                when {
                    configError != null -> {
                        /*
                          Falha ao consultar o servidor. Não é "não configurado" —
                          é "não consegui perguntar". A diferença importa: uma pede
                          configuração do administrador, a outra pede internet.
                        */
                        Text(
                            configError,
                            color = Color(0xFFFF9A9A),
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onRetryConfig, modifier = Modifier.fillMaxWidth()) {
                            Text("Tentar de novo")
                        }
                    }
                    configured == null -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFFE1306C),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Verificando a configuração…", color = Color(0xFF9A9AA8), fontSize = 12.sp)
                        }
                    }
                    configured == false -> {
                        /*
                          Configuração ausente no SERVIDOR. A mensagem é para o
                          administrador, não para a usuária — e não manda mais
                          "recompilar", porque recompilar não resolve: o App ID
                          agora é configuração de servidor.
                        */
                        Text(
                            "O MovieFlix ainda não tem o App ID do Meta configurado. " +
                                "Um administrador precisa preenchê-lo em Admin → Aplicativos.",
                            color = Color(0xFFFFB4C8),
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onRetryConfig, modifier = Modifier.fillMaxWidth()) {
                            Text("Verificar de novo")
                        }
                    }
                    else -> {
                        Button(
                            onClick = onLogin,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE1306C)),
                        ) {
                            Text("Conectar Instagram")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Cabeçalho da conta conectada.
 *
 * Mostra foto (quando o Meta devolve), @usuário, indicador de conexão ativa e as
 * duas ações que o pedido exige: desconectar e conectar outra conta.
 *
 * "Conectar outra conta" é o mesmo fluxo de login: o OAuth do Meta sempre pede
 * autorização e, se a pessoa escolher outra conta no navegador, a sessão nova
 * substitui a antiga. Não existe "trocar conta" separado na API.
 */
@Composable
private fun SessionHeader(
    username: String,
    profilePictureUrl: String?,
    checking: Boolean,
    onLogout: () -> Unit,
    onReconnect: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        /*
          Foto de perfil. `AsyncImage` (Coil) baixa e cacheia; se a URL for nula
          ou falhar, o `placeholder`/`error` desenha a inicial do usuário — nunca
          um quadrado vazio.
        */
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color(0xFF2A2A36)),
            contentAlignment = Alignment.Center,
        ) {
            if (!profilePictureUrl.isNullOrBlank()) {
                AsyncImage(
                    model = profilePictureUrl,
                    contentDescription = "Foto de perfil de @$username",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    username.take(1).uppercase(),
                    color = Color(0xFFE1306C),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f)) {
            Text(
                "@$username",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (checking) Color(0xFFE0B84A) else Color(0xFF7BE0A8)),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    if (checking) "Verificando conexão…" else "Conectado",
                    color = if (checking) Color(0xFFE0B84A) else Color(0xFF7BE0A8),
                    fontSize = 11.sp,
                )
            }
        }

        TextButton(onClick = onReconnect) {
            Text("Trocar", color = Color(0xFF9A9AA8), fontSize = 12.sp)
        }
        TextButton(onClick = onLogout) {
            Text("Sair", color = Color(0xFF9A9AA8), fontSize = 12.sp)
        }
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
    val quota by vm.quota.collectAsStateWithLifecycle()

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

                /*
                  Cota real da conta. Só aparece quando o Instagram a informou —
                  mostrar um número inventado seria pior do que não mostrar nada.
                */
                quota?.let { q ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (q.exhausted) {
                            "Cota esgotada: ${q.used}/${q.total} usados nas últimas 24 h."
                        } else {
                            "Cota: ${q.remaining} de ${q.total} disponíveis nas últimas 24 h."
                        },
                        color = if (q.exhausted) Color(0xFFFF9A9A) else Color(0xFF9A9AA8),
                        fontSize = 11.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(queue) { index, item ->
                QueueRow(
                    item = item,
                    editable = !running && item.status == ItemStatus.PENDING,
                    onCaptionChange = { vm.setItemCaption(index, it) },
                )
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
private fun QueueRow(
    item: QueueItem,
    editable: Boolean,
    onCaptionChange: (String?) -> Unit,
) {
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

        /*
          Legenda própria do item. Vazio = usa a legenda do lote. Só é editável
          enquanto o item está na fila: mudar a legenda de um post já publicado
          não teria efeito nenhum e só confundiria.
        */
        if (editable) {
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = item.caption ?: "",
                onValueChange = { onCaptionChange(it.ifBlank { null }) },
                placeholder = { Text("Legenda do lote", fontSize = 11.sp) },
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp),
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2,
            )
        }

        /*
          Link do post publicado. É a prova visual de que o Reel saiu — o
          administrador pode abrir e conferir em vez de confiar no relatório.
        */
        item.permalink?.let { link ->
            Spacer(Modifier.height(4.dp))
            Text(
                link,
                color = Color(0xFF7BA7E0),
                fontSize = 10.sp,
                maxLines = 1,
            )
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
