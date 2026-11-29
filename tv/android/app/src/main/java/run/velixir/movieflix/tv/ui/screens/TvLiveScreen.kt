package run.velixir.movieflix.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import run.velixir.movieflix.tv.TvViewModel
import run.velixir.movieflix.tv.data.LiveChannel
import run.velixir.movieflix.tv.ui.theme.MfColors
import run.velixir.movieflix.tv.ui.theme.MfDisplay
import run.velixir.movieflix.tv.ui.theme.MfSans

/* ==========================================================================
   TV AO VIVO — tela da Android TV.

   MÓDULO INDEPENDENTE. Não importa nada de TvPlayerScreen.kt e não compartilha
   estado com o player de filmes/séries. O player daqui é próprio (TvLivePlayer,
   em TvLivePlayer.kt), com ExoPlayer separado — o pedido proíbe tocar no player
   de filmes, e um bug aqui não pode alcançá-lo.

   NAVEGAÇÃO POR CONTROLE REMOTO
   Toda a tela é feita de componentes focáveis do Compose (Card com
   `onFocusChanged` + `focusRequester`), o mesmo padrão que já funciona no
   catálogo. D-pad esquerda/direita percorre os canais, cima/baixo troca de
   categoria, OK abre o canal, Voltar fecha o player.
   ========================================================================== */

@Composable
fun TvLiveScreen(vm: TvViewModel) {
    val s by vm.state.collectAsState()
    var activeCat by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<LiveChannel?>(null) }
    // Ticket do canal em reprodução. Sem ele o ExoPlayer recebe 401.
    var ticket by remember { mutableStateOf<String?>(null) }
    var ticketError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Carrega a lista na primeira entrada. O servidor confere o acesso de novo
    // aqui — não confiamos no `liveAllowed` que veio do menu.
    LaunchedEffect(Unit) {
        if (s.liveChannels.isEmpty()) vm.loadLiveChannels()
    }

    // Lista visível (respeita a categoria ativa). Calculada ANTES do player
    // porque a sequência de zapping do controle remoto é exatamente esta lista.
    val cats = s.liveCategories.filter { c -> s.liveChannels.any { it.category == c.code } }
    val visible = activeCat?.let { c -> s.liveChannels.filter { it.category == c } }
        ?: s.liveChannels

    // Player aberto: ocupa a tela inteira, sem o menu lateral.
    val ch = playing
    val tk = ticket
    if (ch != null && tk != null) {
        /*
          TROCA DE CANAL PELO CONTROLE REMOTO.

          A lista visível no momento em que o canal foi aberto é a "sequência de
          zapping": ↑/↓ percorrem exatamente os canais que o usuário estava
          vendo (respeitando a categoria ativa), como numa TV. Ao chegar numa
          ponta, paramos — não damos a volta, para o usuário não se perder.

          A troca pede um ticket NOVO para o canal de destino: o ticket é
          emitido por canal, e reaproveitar o anterior daria 401.
        */
        val zap = visible
        val idx = zap.indexOfFirst { it.id == ch.id }
        // Lambda (e não `fun` local) para não depender de resolução de função
        // local dentro de um composable — mais simples e sem ambiguidade.
        val zapTo: (LiveChannel?) -> Unit = { target ->
            if (target != null && target.playable) {
                ticketError = null
                scope.launch {
                    val t = vm.liveTicket(target.id)
                    if (t != null) {
                        ticket = t
                        playing = target
                    } else {
                        ticketError = "Não foi possível autorizar ${target.name}."
                    }
                }
            }
        }
        val prev: (() -> Unit)? = if (idx > 0) ({ zapTo(zap[idx - 1]) }) else null
        val next: (() -> Unit)? = if (idx >= 0 && idx < zap.size - 1) ({ zapTo(zap[idx + 1]) }) else null
        TvLivePlayer(
            channel = ch,
            streamUrl = vm.liveStreamUrl(ch.id, tk),
            onClose = {
                playing = null
                ticket = null
            },
            onPrev = prev,
            onNext = next,
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MfColors.Bg)
            .padding(horizontal = 40.dp, vertical = 26.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "TV AO VIVO",
                color = MfColors.Text,
                fontFamily = MfDisplay,
                fontSize = 34.sp,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.width(14.dp))
            LiveBadge()
            Spacer(Modifier.width(14.dp))
            if (s.liveMode == "private") {
                Text(
                    "modo privado",
                    color = MfColors.TextDim,
                    fontFamily = MfSans,
                    fontSize = 11.sp,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Falha ao autorizar o canal: avisa aqui, sem abrir um player que não
        // vai tocar (antes o canal abria em tela preta por falta do ticket).
        ticketError?.let { msg ->
            Text(
                msg,
                color = MfColors.Red,
                fontFamily = MfSans,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(10.dp))
        }

        if (cats.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    LiveCatChip("Todos", activeCat == null) { activeCat = null }
                }
                items(cats) { c ->
                    LiveCatChip(c.label, activeCat == c.code) { activeCat = c.code }
                }
            }
            Spacer(Modifier.height(18.dp))
        }

        when {
            s.liveLoading && s.liveChannels.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MfColors.Red)
                }
            }

            s.liveError != null && s.liveChannels.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            s.liveError ?: "",
                            color = MfColors.TextMuted,
                            fontFamily = MfSans,
                            fontSize = 14.sp,
                        )
                        Spacer(Modifier.height(14.dp))
                        LiveCatChip("Tentar de novo", false) { vm.loadLiveChannels() }
                    }
                }
            }

            visible.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Nenhum canal nesta categoria.",
                        color = MfColors.TextMuted,
                        fontFamily = MfSans,
                        fontSize = 14.sp,
                    )
                }
            }

            else -> {
                /*
                  Grade de canais.

                  `minSize = 300.dp` dá 4 colunas numa TV 1080p (área útil ~1180dp
                  depois do menu de 232dp). É o mesmo raciocínio do catálogo, mas
                  com cards mais largos porque aqui o conteúdo é logotipo + texto,
                  não pôster 2:3.
                */
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 300.dp),
                    contentPadding = PaddingValues(bottom = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(visible, key = { it.id }) { ch ->
                        LiveChannelCard(ch) {
                            /*
                              CANAL SEM FONTE NÃO ABRE O PLAYER.

                              O servidor marca `playable = false` quando o
                              último teste real não achou transmissão. Abrir
                              mesmo assim daria tela preta; aqui mostramos o
                              aviso e não pedimos ticket.
                            */
                            if (!ch.playable) {
                                /*
                                  MENSAGEM POR ESTADO REAL, não uma frase genérica.

                                  Antes todo canal não reproduzível recebia o
                                  mesmo texto ("só no aplicativo da emissora"),
                                  inclusive os que estavam apenas fora do ar
                                  naquele momento. Isso confundia: o usuário
                                  procurava um app que não resolveria nada.
                                */
                                ticketError = when (ch.status) {
                                    "TEMPORARIAMENTE INDISPONÍVEL" ->
                                        "${ch.name}: o sinal está fora do ar neste momento. Tente novamente mais tarde."
                                    "SEM FONTE COMPATÍVEL" ->
                                        "${ch.name}: não há fonte de transmissão compatível disponível para este canal."
                                    "REQUER APLICATIVO OU ASSINATURA OFICIAL" ->
                                        "${ch.name}: esta emissora não distribui o sinal em HLS aberto — só no aplicativo ou serviço oficial dela."
                                    else ->
                                        "${ch.name}: este canal não está disponível para reprodução agora."
                                }
                                return@LiveChannelCard
                            }
                            // Pede o ticket ANTES de abrir o player. Sem `?t=`
                            // o ExoPlayer recebe 401 e o canal não toca.
                            ticketError = null
                            scope.launch {
                                val t = vm.liveTicket(ch.id)
                                if (t != null) {
                                    ticket = t
                                    playing = ch
                                } else {
                                    ticketError = "Não foi possível autorizar este canal."
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveBadge() {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x24DF0A15))
            .border(1.dp, Color(0x66DF0A15), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MfColors.RedBright),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "AO VIVO",
            color = MfColors.RedBright,
            fontFamily = MfSans,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
        )
    }
}

@Composable
private fun LiveCatChip(label: String, active: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> MfColors.Red
        active -> MfColors.BgHover
        else -> MfColors.BgCard
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .border(
                1.dp,
                if (focused) MfColors.RedBright else MfColors.Border,
                RoundedCornerShape(999.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (focused || active) MfColors.Text else MfColors.TextMuted,
            fontFamily = MfSans,
            fontSize = 12.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

/**
 * Card de canal.
 *
 * Foco visível: borda vermelha + leve escala + sombra. É o mesmo vocabulário
 * visual do card de filme, para a TV não parecer outro aplicativo.
 */
@Composable
private fun LiveChannelCard(channel: LiveChannel, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) MfColors.BgHover else MfColors.BgCard)
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) MfColors.RedBright else MfColors.Border,
                RoundedCornerShape(14.dp),
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1B1B25), Color(0xFF0E0E14)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = channel.logo,
                contentDescription = channel.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth(0.62f)
                    .aspectRatio(2.4f),
            )
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    "AO VIVO",
                    color = Color.White,
                    fontFamily = MfSans,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            channel.name,
            color = MfColors.Text,
            fontFamily = MfSans,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            channel.description,
            color = MfColors.TextMuted,
            fontFamily = MfSans,
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
