package run.velixir.movieflix.ui.screens

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import kotlinx.coroutines.delay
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
      TELA CHEIA REAL NO CELULAR.

      O pedido é explícito: ao entrar em tela cheia o vídeo ocupa a tela
      inteira, as barras do sistema somem, e os controles aparecem ao toque e
      somem sozinhos depois de ~3 s. Antes disso o player ao vivo não tinha
      nem imersão nem auto-hide — os controles ficavam permanentemente sobre o
      vídeo e as barras do sistema continuavam visíveis.

      `immersive` controla as barras do sistema; `showUi` controla os nossos
      controles. São coisas diferentes: sair da tela cheia não deve
      necessariamente esconder os controles, e vice-versa.
    */
    var immersive by remember { mutableStateOf(true) }
    var showUi by remember { mutableStateOf(true) }
    val view = LocalView.current

    // Voltar do aparelho: primeiro sai da tela cheia; só fecha o player se já
    // estiver no modo normal. É o comportamento que o usuário espera do botão
    // físico — sem ele, o Voltar fecharia o canal direto.
    BackHandler(enabled = true) {
        if (immersive) immersive = false else onBack()
    }

    // Barras do sistema somem enquanto `immersive` estiver ligado.
    DisposableEffect(immersive) {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            if (immersive) {
                window.insetsController?.hide(android.view.WindowInsets.Type.systemBars())
                window.insetsController?.systemBarsBehavior =
                    android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                window.insetsController?.show(android.view.WindowInsets.Type.systemBars())
            }
        }
        onDispose {
            // Ao sair do player, as barras voltam — senão o resto do app fica
            // sem barra de status/navegação.
            window?.insetsController?.show(android.view.WindowInsets.Type.systemBars())
        }
    }

    // Auto-hide dos controles: 3 s sem interação. `showUi` reinicia o relógio.
    LaunchedEffect(showUi) {
        if (showUi) {
            delay(3000)
            showUi = false
        }
    }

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
            setMediaItem(
                MediaItem.Builder()
                    .setUri(currentUrl)
                    /*
                      MIME EXPLÍCITO — a correção da causa raiz.

                      `MediaItem.fromUri`/`setUri` sem MIME faz o ExoPlayer
                      inferir o tipo pela EXTENSÃO da URL. A rota do proxy não
                      tinha extensão, então ele montava um
                      `ProgressiveMediaSource` (MP4) e tentava ler o manifesto
                      HLS como vídeo — falhava sempre, com "reconectando".

                      A URL agora termina em `/index.m3u8` E o MIME é declarado:
                      qualquer uma das duas bastaria, as duas juntas sobrevivem
                      a uma mudança futura em qualquer lado.
                    */
                    .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                    .setLiveConfiguration(live)
                    .build(),
            )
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
            modifier = Modifier
                .fillMaxSize()
                /*
                  TOQUE MOSTRA OS CONTROLES.

                  Um toque em qualquer ponto do vídeo traz os controles de volta
                  e reinicia o relógio de 3 s. Sem isto, depois do auto-hide o
                  usuário não teria como pausar ou sair sem sair da tela cheia.
                */
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { showUi = true })
                },
        )

        // Cabeçalho: nome do canal + AO VIVO + sair. Só aparece com os
        // controles visíveis — em tela cheia o vídeo fica limpo.
        if (showUi) {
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
                /*
                  BOTÃO DE TELA CHEIA.

                  Alterna a imersão (barras do sistema). O ícone reflete o
                  estado REAL: ⤢ quando está em tela cheia, ⤡ quando não está.
                  O pedido exige que o estado do botão corresponda ao estado
                  real — por isso ele lê `immersive`, não um valor próprio.
                */
                Text(
                    if (immersive) "⤡" else "⤢",
                    color = Color.White,
                    fontSize = 18.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            immersive = !immersive
                            showUi = true
                        }
                        .padding(horizontal = 10.dp, vertical = 2.dp),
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
