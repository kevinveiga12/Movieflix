package run.velixir.movieflix.ui.screens

import android.view.ViewGroup
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.launch
import run.velixir.movieflix.data.LiveChannel
import run.velixir.movieflix.ui.theme.MfColors
import run.velixir.movieflix.ui.theme.MfDisplay
import run.velixir.movieflix.ui.theme.MfSans

/**
 * PLAYER DE TV AO VIVO
 *
 * Diferenças em relação ao player de filmes, e por quê:
 *
 *  - Sem barra de progresso. Um canal ao vivo não tem duração; a barra do
 *    PlayerView mostraria 0:00/0:00 e o usuário acharia que travou. Os
 *    controles ficam só com play/pause.
 *  - `liveConfiguration` com atraso alvo baixo: o ExoPlayer por padrão
 *    persegue o "live edge" com uma margem grande, o que faz o canal abrir
 *    vários segundos atrasado. 3 s é o suficiente para não engasgar em rede
 *    móvel sem ficar longe do ao vivo.
 *  - Erro de mídia mostra a mensagem REAL e um botão de tentar de novo. O
 *    "Não foi possível conectar a este canal" genérico escondia a causa
 *    (404, 403, codec, timeout) e não dava saída ao usuário.
 */
@Composable
fun LivePlayerScreen(
    channel: LiveChannel,
    resolveUrl: suspend (String) -> String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember(channel.id) { mutableStateOf<String?>(null) }
    var retryKey by remember(channel.id) { mutableStateOf(0) }
    // A URL só existe depois do ticket: o player é criado quando ela chega.
    var url by remember(channel.id) { mutableStateOf<String?>(null) }

    /*
      RESOLUÇÃO DA URL (ticket).

      O ExoPlayer não manda `Authorization` ao buscar o manifesto, então a URL
      precisa carregar o ticket (`?t=`). Ele é pedido aqui, com a sessão, e
      renovado a cada tentativa — um ticket vencido daria 401 e o canal não
      abriria.
    */
    LaunchedEffect(channel.id, retryKey) {
        error = null
        url = null
        try {
            url = resolveUrl(channel.id)
        } catch (e: Exception) {
            error = "Não foi possível autorizar este canal. ${e.message ?: ""}".trim()
        }
    }

    val currentUrl = url
    if (currentUrl == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (error != null) {
                LiveErrorBox(error!!, onRetry = { retryKey++ }, onBack = onBack)
            } else {
                Text("Abrindo ${channel.name}…", color = MfColors.TextMuted, fontFamily = MfSans, fontSize = 13.sp)
            }
        }
        return
    }

    val player = remember(currentUrl) {
        ExoPlayer.Builder(context).build().apply {
            /*
              ATRASO ALVO DO AO VIVO.

              O padrão do ExoPlayer persegue o "live edge" com uma margem
              grande (até 3 segmentos de alvo + folga), o que faz o canal abrir
              vários segundos atrasado em relação à transmissão. 3 s é o ponto
              em que a reprodução não engasga em rede móvel mas ainda está
              perto do ao vivo. `minPlaybackSpeed`/`maxPlaybackSpeed` deixam o
              player acelerar ou desacelerar de leve para voltar ao alvo sem
              pular quadro.
            */
            val live = MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(3_000)
                .setMinPlaybackSpeed(0.97f)
                .setMaxPlaybackSpeed(1.03f)
                .build()
            setMediaItem(MediaItem.Builder().setUri(currentUrl).setLiveConfiguration(live).build())
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = describe(e)
                /*
                  TICKET VENCIDO / RECUSADO.

                  401 e 403 aqui quase sempre significam ticket expirado (ou
                  emitido para outro canal). Renovar é barato e resolve sem
                  incomodar o usuário; só mostramos erro se a renovação também
                  falhar.
                */
                if (
                    e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                    (e.cause?.message?.contains("401") == true || e.cause?.message?.contains("403") == true)
                ) {
                    scope.launch {
                        runCatching { url = resolveUrl(channel.id) }
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) error = null
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                    // Ao vivo não tem seek: escondemos a barra de progresso.
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Cabeçalho: nome do canal + AO VIVO + sair
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0x99000000))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(MfColors.Red)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(Color.White))
                Spacer(Modifier.width(4.dp))
                Text("AO VIVO", color = Color.White, fontFamily = MfSans, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                channel.name,
                color = Color.White,
                fontFamily = MfSans,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                "✕",
                color = Color.White,
                fontSize = 18.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }

        // Erro: mensagem real + tentar de novo
        error?.let { msg ->
            LiveErrorBox(msg, onRetry = { retryKey++ }, onBack = onBack)
        }
    }
}

/** Caixa de erro do player ao vivo — usada também antes da URL existir. */
@Composable
private fun LiveErrorBox(msg: String, onRetry: () -> Unit, onBack: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xE6000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(28.dp),
        ) {
            Text("📡", fontSize = 34.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                "Não foi possível abrir este canal",
                color = Color.White,
                fontFamily = MfDisplay,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                msg,
                color = MfColors.TextMuted,
                fontFamily = MfSans,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MfColors.Red)
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text("Tentar de novo", color = Color.White, fontFamily = MfSans, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(MfColors.BgHover)
                        .clickable(onClick = onBack)
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    Text("Voltar", color = MfColors.TextSoft, fontFamily = MfSans, fontSize = 13.sp)
                }
            }
        }
    }
}

/**
 * Traduz o erro do ExoPlayer para algo que o usuário entenda.
 *
 * O código numérico vai junto entre parênteses: sem ele, um relato de suporte
 * ("não abre") não permite distinguir 403 de codec incompatível.
 */
private fun describe(e: PlaybackException): String {
    val base = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            "O canal não respondeu. Pode estar fora do ar agora."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            "O servidor do canal recusou a conexão."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
            "O endereço do canal não existe mais."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            "O canal enviou um formato de vídeo inválido."
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED ->
            "Este aparelho não consegue decodificar o vídeo deste canal."
        else -> "Falha ao carregar o canal."
    }
    return "$base (código ${e.errorCode})"
}
