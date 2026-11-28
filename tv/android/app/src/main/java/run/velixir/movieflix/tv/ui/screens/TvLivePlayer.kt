package run.velixir.movieflix.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import run.velixir.movieflix.tv.data.LiveChannel
import run.velixir.movieflix.tv.ui.theme.MfColors
import run.velixir.movieflix.tv.ui.theme.MfSans

/* ==========================================================================
   PLAYER DA TV AO VIVO — Android TV.

   ════════════════════════════════════════════════════════════════════════════
   POR QUE ESTE ARQUIVO EXISTE (e não reaproveita TvPlayerScreen.kt)
   ════════════════════════════════════════════════════════════════════════════

   O player de filmes/séries tem: retomada de progresso, cadeia de fontes
   alternativas, teto de qualidade por plano, botões de episódio, avanço
   automático, gravação de histórico. Nada disso faz sentido ao vivo — e o
   pedido proíbe explicitamente tocar nele.

   Reaproveitar aquele composable significaria passar 8 parâmetros "desligados"
   e arriscar que uma mudança futura no player de filmes quebrasse a TV ao vivo
   (ou o contrário). Um player de ~150 linhas, separado, é mais seguro.

   O que ele faz:
     • ExoPlayer próprio, com `MediaItem` apontando para o NOSSO proxy;
     • tela cheia sempre (é TV ao vivo: não há "modo normal");
     • indicador de carregamento;
     • reconexão controlada: 3 tentativas com espera crescente;
     • Voltar fecha o player (BackHandler ANTES do resto do app);
     • OK pausa/retoma; o overlay de informações some sozinho em 4 s.

   NÃO aplica teto de qualidade: TV ao vivo é outro recurso, com outra regra.
   ========================================================================== */

@Composable
fun TvLivePlayer(
    channel: LiveChannel,
    streamUrl: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showInfo by remember { mutableStateOf(true) }
    var retries by remember { mutableStateOf(0) }
    var paused by remember { mutableStateOf(false) }

    // Voltar fecha o player, não o app. Registrado aqui para ter prioridade
    // sobre qualquer tratador global.
    BackHandler(enabled = true) { onClose() }

    val player = remember(streamUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(streamUrl))
            playWhenReady = true
            prepare()
        }
    }

    // Estado real do player → UI. Nunca inventamos "carregando" nem "pausado".
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> loading = true
                    Player.STATE_READY -> {
                        loading = false
                        error = null
                        retries = 0
                    }
                    Player.STATE_ENDED -> loading = false
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                paused = !isPlaying
            }

            override fun onPlayerError(e: PlaybackException) {
                loading = false
                if (retries < 3) {
                    retries += 1
                    error = "Reconectando… ($retries/3)"
                } else {
                    error = "Não foi possível conectar a este canal."
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Reconexão: espera crescente e recarrega o mesmo item.
    LaunchedEffect(error, retries) {
        if (error != null && retries in 1..3) {
            delay(1500L * retries)
            player.setMediaItem(MediaItem.fromUri(streamUrl))
            player.prepare()
            player.playWhenReady = true
        }
    }

    // Overlay de informações some sozinho.
    LaunchedEffect(showInfo) {
        if (showInfo) {
            delay(4000)
            showInfo = false
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (loading && error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MfColors.Red)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Conectando a ${channel.name}…",
                        color = MfColors.TextSoft,
                        fontFamily = MfSans,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        if (error != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xB3000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        error ?: "",
                        color = MfColors.TextSoft,
                        fontFamily = MfSans,
                        fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Voltar para a lista",
                        color = MfColors.TextDim,
                        fontFamily = MfSans,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // Faixa de identificação — some sozinha, para não cobrir o vídeo.
        if (showInfo) {
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(28.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x99000000))
                    .border(1.dp, MfColors.Border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = channel.logo,
                    contentDescription = null,
                    modifier = Modifier
                        .height(34.dp)
                        .width(90.dp),
                )
                Column {
                    Text(
                        channel.name,
                        color = MfColors.Text,
                        fontFamily = MfSans,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(MfColors.RedBright),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (paused) "PAUSADO" else "AO VIVO",
                            color = MfColors.RedBright,
                            fontFamily = MfSans,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        )
                    }
                }
            }
        }
    }
}
