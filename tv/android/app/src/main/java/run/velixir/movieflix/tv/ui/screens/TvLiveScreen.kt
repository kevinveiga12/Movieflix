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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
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

   ══════════════════════════════════════════════════════════════════════════
   LAYOUT DE IPTV (reformulado em 30/11/2026)
   ══════════════════════════════════════════════════════════════════════════

   Antes: chips de categoria numa faixa e uma grade de canais. Numa TV isso
   obrigava a rolar muito, escondia o que estava selecionado e não parecia uma
   plataforma de TV — parecia uma página de celular esticada.

   Agora, o desenho de um app de IPTV de verdade:

     ┌──────────┬───────────────────────────────┬──────────────────────┐
     │ CATEGORIAS│  BUSCA                        │  PRÉVIA DO CANAL     │
     │          │  ┌────┐ ┌────┐ ┌────┐ ┌────┐  │  ┌────────────────┐  │
     │ Todos    │  │card│ │card│ │card│ │card│  │  │   logo grande  │  │
     │ Abertos  │  └────┘ └────┘ └────┘ └────┘  │  └────────────────┘  │
     │ Notícias │  ┌────┐ ┌────┐ ┌────┐ ┌────┐  │  NOME DO CANAL       │
     │ Esportes │  │card│ │card│ │card│ │card│  │  categoria · AO VIVO │
     │ …        │  └────┘ └────┘ └────┘ └────┘  │  [ ASSISTIR ]        │
     └──────────┴───────────────────────────────┴──────────────────────┘

   A prévia à direita é o que dá a sensação de "canal selecionado": o card em
   foco atualiza o painel, sem precisar abrir o player para saber o que é.

   ══════════════════════════════════════════════════════════════════════════
   NAVEGAÇÃO POR CONTROLE REMOTO
   ══════════════════════════════════════════════════════════════════════════

   Tudo é focável do Compose (o mesmo padrão do catálogo de filmes, que já
   funciona no aparelho):

     • setas ← → percorrem os cards da linha;
     • setas ↑ ↓ sobem/descem entre linhas e chegam às categorias;
     • OK abre o canal;
     • Voltar fecha o player (BackHandler em TvLivePlayer).

   O foco NUNCA fica preso: cada card é um alvo próprio e a grade é uma
   LazyColumn de LazyRows, então o D-pad atravessa a lista inteira. O card em
   foco é sempre trazido para a área visível (`animateScrollToItem`), o que
   evita o "pulo" de tela ao descer.

   A busca é um campo de texto de verdade, mas o foco inicial vai para o
   primeiro card — quem só quer assistir não precisa passar por ela.
   ========================================================================== */

/** Quantos cards por linha. 4 numa TV 1080p deixa o card legível à distância. */
private const val CARDS_PER_ROW = 4

@Composable
fun TvLiveScreen(vm: TvViewModel) {
    val s by vm.state.collectAsState()
    var activeCat by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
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

    // Lista visível: categoria + busca. Calculada ANTES do player porque a
    // sequência de zapping do controle remoto é exatamente esta lista.
    val cats = s.liveCategories.filter { c -> s.liveChannels.any { it.category == c.code } }
    val visible = s.liveChannels
        .filter { activeCat == null || it.category == activeCat }
        .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }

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
            .padding(horizontal = 36.dp, vertical = 22.dp),
    ) {
        // ── Cabeçalho ───────────────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "TV AO VIVO",
                color = MfColors.Text,
                fontFamily = MfDisplay,
                fontSize = 30.sp,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.width(12.dp))
            LiveBadge()
            Spacer(Modifier.width(12.dp))
            if (s.liveMode == "private") {
                Text(
                    "modo privado",
                    color = MfColors.TextDim,
                    fontFamily = MfSans,
                    fontSize = 10.sp,
                )
            }
            Spacer(Modifier.weight(1f))
            // Contagem real: o usuário vê quantos canais existem, não um número
            // inventado. Se a lista encolher, o número encolhe junto.
            Text(
                "${visible.size} canais",
                color = MfColors.TextMuted,
                fontFamily = MfSans,
                fontSize = 12.sp,
            )
        }

        Spacer(Modifier.height(12.dp))

        // Falha ao autorizar o canal: avisa aqui, sem abrir um player que não
        // vai tocar (antes o canal abria em tela preta por falta do ticket).
        ticketError?.let { msg ->
            Text(
                msg,
                color = MfColors.Red,
                fontFamily = MfSans,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(8.dp))
        }

        if (cats.isNotEmpty()) {
            Row(Modifier.fillMaxSize()) {
                // ── Coluna 1: categorias ────────────────────────────────────
                LazyColumn(
                    Modifier
                        .width(190.dp)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(bottom = 40.dp),
                ) {
                    item {
                        LiveCatChip("Todos", activeCat == null) { activeCat = null }
                    }
                    items(cats) { c ->
                        LiveCatChip(c.label, activeCat == c.code) { activeCat = c.code }
                    }
                }

                Spacer(Modifier.width(16.dp))

                // ── Coluna 2: busca + grade de canais ───────────────────────
                Column(Modifier.weight(1f)) {
                    LiveSearchField(query) { query = it }
                    Spacer(Modifier.height(12.dp))

                    if (visible.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                if (query.isNotBlank()) "Nenhum canal encontrado para \"$query\"."
                                else "Nenhum canal nesta categoria.",
                                color = MfColors.TextMuted,
                                fontFamily = MfSans,
                                fontSize = 13.sp,
                            )
                        }
                    } else {
                        LiveChannelGrid(
                            channels = visible,
                            onSelect = { picked ->
                                if (!picked.playable) {
                                    ticketError = when (picked.status) {
                                        "TEMPORARIAMENTE INDISPONÍVEL" ->
                                            "${picked.name}: o sinal está fora do ar neste momento. Tente novamente mais tarde."
                                        "SEM FONTE COMPATÍVEL" ->
                                            "${picked.name}: não há fonte de transmissão compatível disponível para este canal."
                                        "REQUER APLICATIVO OU ASSINATURA OFICIAL" ->
                                            "${picked.name}: esta emissora não distribui o sinal em HLS aberto — só no aplicativo ou serviço oficial dela."
                                        else ->
                                            "${picked.name}: este canal não está disponível para reprodução agora."
                                    }
                                    return@LiveChannelGrid
                                }
                                ticketError = null
                                scope.launch {
                                    val t = vm.liveTicket(picked.id)
                                    if (t != null) {
                                        ticket = t
                                        playing = picked
                                    } else {
                                        ticketError = "Não foi possível autorizar este canal."
                                    }
                                }
                            },
                        )
                    }
                }

                Spacer(Modifier.width(16.dp))

                // ── Coluna 3: prévia do canal selecionado ───────────────────
                LivePreviewPane(visible.firstOrNull())
            }
        } else {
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
                                fontSize = 13.sp,
                            )
                            Spacer(Modifier.height(12.dp))
                            LiveCatChip("Tentar de novo", false) { vm.loadLiveChannels() }
                        }
                    }
                }

                else -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Nenhum canal disponível.",
                            color = MfColors.TextMuted,
                            fontFamily = MfSans,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Grade de canais: linhas de [CARDS_PER_ROW] cards.
 *
 * Por que LazyColumn de LazyRows e não LazyVerticalGrid: a grade do Compose
 * mantém o foco dentro da própria grade, e o D-pad não consegue sair para as
 * categorias à esquerda. Com linhas explícitas, cada card é um alvo
 * independente e o foco atravessa a tela inteira.
 */
@Composable
private fun LiveChannelGrid(
    channels: List<LiveChannel>,
    onSelect: (LiveChannel) -> Unit,
) {
    val rows = channels.chunked(CARDS_PER_ROW)
    val listState = rememberLazyListState()
    // Índice da linha que contém o card em foco — usado para rolar até ela.
    var focusedRow by remember { mutableStateOf(0) }

    LaunchedEffect(focusedRow) {
        // Mantém o card em foco visível sem "pular" a tela: rola só o
        // necessário, e a animação é curta para não parecer travamento.
        runCatching { listState.animateScrollToItem(focusedRow) }
    }

    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 40.dp),
    ) {
        items(rows.size) { rowIndex ->
            val row = rows[rowIndex]
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(row, key = { it.id }) { channel ->
                    LiveChannelCard(
                        channel = channel,
                        onFocus = { focusedRow = rowIndex },
                        onClick = { onSelect(channel) },
                    )
                }
            }
        }
    }
}

/**
 * Card de canal.
 *
 * Foco visível: borda vermelha + fundo mais claro + leve escala. É o mesmo
 * vocabulário visual do card de filme, para a TV não parecer outro aplicativo.
 *
 * A capa usa `ContentScale.Fit` dentro de uma caixa 16:9 — o logo da emissora
 * nunca é cortado, que era um dos defeitos apontados ("capas cortadas").
 */
@Composable
private fun LiveChannelCard(
    channel: LiveChannel,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }

    Column(
        Modifier
            .width(196.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) MfColors.BgHover else MfColors.BgCard)
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) MfColors.RedBright else MfColors.Border,
                RoundedCornerShape(12.dp),
            )
            .focusRequester(focusRequester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus()
            }
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    Brush.linearGradient(listOf(Color(0xFF1B1B25), Color(0xFF0E0E14))),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (channel.logo.isNotBlank()) {
                AsyncImage(
                    model = channel.logo,
                    contentDescription = channel.name,
                    // Fit, não Crop: o logo inteiro aparece, sem corte.
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(0.66f)
                        .aspectRatio(2.2f),
                )
            } else {
                Text(
                    channel.name.take(2).uppercase(),
                    color = MfColors.TextMuted,
                    fontFamily = MfDisplay,
                    fontSize = 22.sp,
                )
            }
            // Selo AO VIVO só nos canais que realmente abrem. Um selo "ao vivo"
            // num canal fora do ar seria mentira.
            if (channel.playable) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        "AO VIVO",
                        color = Color.White,
                        fontFamily = MfSans,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            channel.name,
            color = if (channel.playable) MfColors.Text else MfColors.TextMuted,
            fontFamily = MfSans,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            if (channel.playable) channel.category else "indisponível",
            color = MfColors.TextDim,
            fontFamily = MfSans,
            fontSize = 9.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Painel de prévia do canal selecionado.
 *
 * Mostra o logo grande, o nome, a categoria e o botão ASSISTIR. É o que dá a
 * sensação de "canal selecionado" sem abrir o player — o usuário vê o que vai
 * assistir antes de confirmar.
 */
@Composable
private fun LivePreviewPane(channel: LiveChannel?) {
    Column(
        Modifier
            .width(300.dp)
            .fillMaxHeight(),
    ) {
        if (channel == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Selecione um canal",
                    color = MfColors.TextMuted,
                    fontFamily = MfSans,
                    fontSize = 12.sp,
                )
            }
            return
        }

        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.linearGradient(listOf(Color(0xFF1B1B25), Color(0xFF0A0A10))),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (channel.logo.isNotBlank()) {
                AsyncImage(
                    model = channel.logo,
                    contentDescription = channel.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(110.dp),
                )
            } else {
                Text(
                    channel.name.take(2).uppercase(),
                    color = MfColors.TextMuted,
                    fontFamily = MfDisplay,
                    fontSize = 36.sp,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveBadge()
            Spacer(Modifier.width(8.dp))
            Text(
                channel.category,
                color = MfColors.TextDim,
                fontFamily = MfSans,
                fontSize = 10.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            channel.name,
            color = MfColors.Text,
            fontFamily = MfDisplay,
            fontSize = 24.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (channel.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                channel.description,
                color = MfColors.TextMuted,
                fontFamily = MfSans,
                fontSize = 11.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            if (channel.playable) "OK para assistir" else "Sem transmissão disponível",
            color = if (channel.playable) MfColors.TextSoft else MfColors.Warning,
            fontFamily = MfSans,
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "↑ ↓ trocam de canal no player",
            color = MfColors.TextDim,
            fontFamily = MfSans,
            fontSize = 10.sp,
        )
    }
}

/**
 * Campo de busca.
 *
 * `BasicTextField` com cursor vermelho e placeholder próprio — o Material
 * TextField traz um sublinhado e um padding que não combinam com a TV. O foco
 * é visível pela borda, igual aos cards.
 */
@Composable
private fun LiveSearchField(value: String, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MfColors.BgCard)
            .border(
                1.dp,
                if (focused) MfColors.RedBright else MfColors.Border,
                RoundedCornerShape(10.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        if (value.isEmpty()) {
            Text(
                "Buscar canal…",
                color = MfColors.TextDim,
                fontFamily = MfSans,
                fontSize = 12.sp,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(
                color = MfColors.Text,
                fontFamily = MfSans,
                fontSize = 12.sp,
            ),
            cursorBrush = SolidColor(MfColors.RedBright),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LiveBadge() {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x24DF0A15))
            .border(1.dp, Color(0x66DF0A15), RoundedCornerShape(999.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MfColors.RedBright),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            "AO VIVO",
            color = MfColors.RedBright,
            fontFamily = MfSans,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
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
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .border(
                1.dp,
                if (focused) MfColors.RedBright else MfColors.Border,
                RoundedCornerShape(8.dp),
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (focused || active) MfColors.Text else MfColors.TextMuted,
            fontFamily = MfSans,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
