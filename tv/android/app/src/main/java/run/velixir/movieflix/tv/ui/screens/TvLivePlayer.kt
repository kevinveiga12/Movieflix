package run.velixir.movieflix.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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

   ══════════════════════════════════════════════════════════════════════════
   A CAUSA DO "CONECTANDO → RECONECTANDO 1/2/3 → NÃO FOI POSSÍVEL CONECTAR"
   ══════════════════════════════════════════════════════════════════════════

   O player montava o item assim:

       setMediaItem(MediaItem.fromUri(streamUrl))

   e `streamUrl` era `.../api/live-tv/stream?c=record&t=...` — SEM extensão.

   O ExoPlayer decide o tipo de mídia por `Util.inferContentType(uri)`, que
   olha a EXTENSÃO do último segmento do caminho. Sem `.m3u8` ele devolve
   CONTENT_TYPE_OTHER, e o `DefaultMediaSourceFactory` monta um
   **ProgressiveMediaSource** — o mesmo que usa para um MP4.

   Resultado: o ExoPlayer baixava o manifesto HLS (texto) e tentava
   interpretá-lo como MP4. O `Mp4Extractor` não achava a caixa `ftyp`, lançava
   `ParserException`, o listener contava uma tentativa, recarregava o MESMO
   item, falhava de novo — três vezes — e desistia. Era exatamente a sequência
   que o usuário descreveu, e ela acontecia com TODOS os canais, inclusive os
   que o servidor servia perfeitamente.

   O proxy nunca esteve quebrado: manifesto, variante e segmento respondem 200
   com bytes reais (verificado com o servidor local). Quem errava era o
   cliente, ao não dizer que aquilo era HLS.

   A CORREÇÃO, em duas camadas independentes:
     1. a URL passa a terminar em `/index.m3u8` (a rota já aceita `/stream/:ext`);
     2. o `MediaItem` declara `setMimeType(MimeTypes.APPLICATION_M3U8)`.

   Qualquer uma das duas bastaria. As duas juntas sobrevivem a uma mudança
   futura em qualquer lado — se alguém encurtar a URL de novo, o MIME segura;
   se o MIME for removido, a extensão segura.

   ══════════════════════════════════════════════════════════════════════════
   RECUPERAÇÃO DE FALHAS
   ══════════════════════════════════════════════════════════════════════════

   Antes: 3 tentativas automáticas e, no fim, um texto morto na tela. O usuário
   não tinha como tentar de novo sem sair e voltar.

   Agora: no máximo 3 tentativas automáticas com espera crescente (1,2 s →
   2,4 s → 3,6 s), e depois um botão "Tentar novamente" focável pelo D-pad.
   A mensagem diz QUAL foi o problema (rede, manifesto, decodificação), não um
   genérico "não foi possível conectar". Nunca há laço infinito: o contador só
   reinicia por ação do usuário.

   NÃO aplica teto de qualidade: TV ao vivo é outro recurso, com outra regra.
   ========================================================================== */

/** Quantas tentativas automáticas antes de entregar o botão ao usuário. */
private const val MAX_AUTO_RETRIES = 3

/**
 * Traduz o erro do ExoPlayer numa frase que o usuário entende.
 *
 * O código numérico sozinho não ajuda ninguém na sala; o que importa é se o
 * problema é a rede, o manifesto do canal ou o formato do vídeo.
 */
private fun describeError(e: PlaybackException?): String {
    if (e == null) return "Não foi possível conectar a este canal."
    return when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
            "Falha de rede ao buscar o canal. Verifique a conexão da TV."

        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION ->
            "O servidor do canal recusou a transmissão."

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
            "O canal enviou uma transmissão em formato inválido."

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            "Este aparelho não consegue decodificar o vídeo deste canal."

        else -> "Não foi possível conectar a este canal."
    }
}

@Composable
fun TvLivePlayer(
    channel: LiveChannel,
    streamUrl: String,
    onClose: () -> Unit,
    onPrev: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showInfo by remember { mutableStateOf(true) }
    var retries by remember { mutableIntStateOf(0) }
    var paused by remember { mutableStateOf(false) }
    // Muda a cada "Tentar novamente": reinicia o player sem recriar o composable.
    var attempt by remember { mutableIntStateOf(0) }

    /*
      FOCO PARA O D-PAD.

      Sem um alvo focável, o Compose não entrega os eventos de tecla ao
      `onPreviewKeyEvent` e as setas ↑/↓ não trocariam de canal. Pedimos o foco
      assim que o player monta e o mantemos enquanto ele estiver aberto.
    */
    val focus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
    }

    // Voltar fecha o player, não o app. Registrado aqui para ter prioridade
    // sobre qualquer tratador global.
    BackHandler(enabled = true) { onClose() }

    /*
      O ITEM DE MÍDIA — a correção da causa raiz.

      `setMimeType(APPLICATION_M3U8)` é o que faz o `DefaultMediaSourceFactory`
      escolher `HlsMediaSource` em vez de `ProgressiveMediaSource`. Sem isto, o
      ExoPlayer tenta ler o manifesto como MP4 e falha sempre.
    */
    val mediaItem = remember(streamUrl) {
        MediaItem.Builder()
            .setUri(streamUrl)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
    }

    val player = remember(streamUrl, attempt) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(mediaItem)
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
                if (retries < MAX_AUTO_RETRIES) {
                    retries += 1
                    error = "Reconectando… ($retries/$MAX_AUTO_RETRIES)"
                } else {
                    // Tentativas esgotadas: mensagem específica + botão manual.
                    error = describeError(e)
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    /*
      RECONEXÃO AUTOMÁTICA — com teto.

      Espera crescente (1,2 s → 2,4 s → 3,6 s) para não martelar um servidor que
      já está com problema. Ao chegar em MAX_AUTO_RETRIES, para: quem decide
      tentar de novo é o usuário, pelo botão.
    */
    LaunchedEffect(error, retries) {
        if (error != null && retries in 1..MAX_AUTO_RETRIES) {
            delay(1200L * retries)
            player.setMediaItem(mediaItem)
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

    // Erro definitivo: o foco vai para o botão, senão o D-pad não o alcança.
    val exhausted = error != null && retries >= MAX_AUTO_RETRIES
    LaunchedEffect(exhausted) {
        if (exhausted) runCatching { retryFocus.requestFocus() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            /*
              TROCA DE CANAL PELO CONTROLE REMOTO.

              ↑ = canal anterior, ↓ = próximo canal — sem voltar à lista, como
              numa TV convencional. Usamos `onPreviewKeyEvent` (e não
              `onKeyEvent`) para interceptar a tecla ANTES de qualquer
              componente interno; devolvemos `true` para consumi-la e impedir
              que o D-pad mova o foco para fora do player.

              Com o erro esgotado, as setas ficam livres para o botão — por isso
              o `if (!exhausted)`.
            */
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (exhausted) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionUp -> {
                        if (onPrev != null) {
                            showInfo = true
                            onPrev()
                            true
                        } else false
                    }
                    Key.DirectionDown -> {
                        if (onNext != null) {
                            showInfo = true
                            onNext()
                            true
                        } else false
                    }
                    else -> false
                }
            },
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
                    Spacer(Modifier.height(18.dp))
                    if (exhausted) {
                        RetryButton(
                            focusRequester = retryFocus,
                            onClick = {
                                // Reinicia o ciclo: novo player, contador zerado.
                                retries = 0
                                error = null
                                loading = true
                                attempt += 1
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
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

/**
 * Botão "Tentar novamente".
 *
 * `focusable()` explícito + `focusRequester`: sem os dois, o D-pad não chega
 * nele (o mesmo problema que já apareceu no diálogo de atualização). O anel
 * vermelho é o mesmo vocabulário de foco do resto do app.
 */
@Composable
private fun RetryButton(focusRequester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (focused) MfColors.Red else MfColors.BgCard)
            .border(
                2.dp,
                if (focused) MfColors.RedBright else MfColors.Border,
                RoundedCornerShape(999.dp),
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 12.dp),
    ) {
        Text(
            "Tentar novamente",
            color = MfColors.Text,
            fontFamily = MfSans,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
