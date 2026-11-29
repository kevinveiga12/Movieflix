package run.velixir.movieflix.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.net.Uri
import coil.compose.AsyncImage
import run.velixir.movieflix.AppViewModel
import run.velixir.movieflix.data.LiveChannel
import run.velixir.movieflix.ui.Chip
import run.velixir.movieflix.ui.EmptyState
import run.velixir.movieflix.ui.ErrorBox
import run.velixir.movieflix.ui.LoadingBox
import run.velixir.movieflix.ui.theme.MfColors
import run.velixir.movieflix.ui.theme.MfDisplay
import run.velixir.movieflix.ui.theme.MfSans

/**
 * TV AO VIVO — grade de canais.
 *
 * Estrutura: busca → chips de categoria → grade de canais.
 *
 * A grade é `LazyVerticalGrid` com 3 colunas. O card é 16:9 (formato de
 * logotipo de emissora, não de pôster) e mostra o logo sobre um fundo escuro,
 * o nome e o selo AO VIVO. Quando o logo falha, cai nas iniciais do canal —
 * sem isso, metade dos cards ficaria com um retângulo vazio, porque muitos
 * canais do catálogo não têm `tvg-logo`.
 *
 * O filtro é LOCAL: o servidor manda a lista inteira uma vez e a tela recorta
 * por categoria e busca. Com 2 mil canais isso é instantâneo e evita uma ida
 * ao servidor a cada tecla.
 */
@Composable
fun LiveTvScreen(
    vm: AppViewModel,
    onPlay: (LiveChannel) -> Unit,
) {
    val s by vm.state.collectAsState()
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (s.liveChannels.isEmpty() && !s.liveLoading) vm.loadLive()
    }

    // Recorte local: categoria + busca.
    val visible = remember(s.liveChannels, s.liveCategory, query) {
        s.liveChannels.filter { ch ->
            val okCat = s.liveCategory.isBlank() || ch.category == s.liveCategory
            val okQ = query.isBlank() ||
                ch.name.contains(query, ignoreCase = true) ||
                ch.category.contains(query, ignoreCase = true)
            okCat && okQ
        }
    }

    Column(Modifier.fillMaxSize().background(MfColors.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "TV ao vivo",
                    color = MfColors.Text,
                    fontFamily = MfDisplay,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    when {
                        s.liveLoading -> "Carregando canais…"
                        s.liveChannels.isNotEmpty() -> "${s.liveChannels.size} canais disponíveis"
                        else -> "Canais ao vivo"
                    },
                    color = MfColors.TextMuted,
                    fontFamily = MfSans,
                    fontSize = 12.sp,
                )
            }
            LiveBadge()
        }

        when {
            s.liveLoading && s.liveChannels.isEmpty() -> LoadingBox()

            s.liveError != null && s.liveChannels.isEmpty() ->
                ErrorBox(s.liveError!!) { vm.loadLive() }

            // Sem permissão: explica o motivo em vez de mostrar grade vazia.
            !s.liveAllowed && s.liveChannels.isEmpty() -> NoAccessBox(s.liveReason)

            else -> {
                SearchField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                Spacer(Modifier.height(10.dp))

                if (s.liveCategories.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            Chip(
                                label = "Todos",
                                selected = s.liveCategory.isBlank(),
                                onClick = { vm.filterLive(category = "") },
                            )
                        }
                        items(s.liveCategories) { cat ->
                            Chip(
                                label = cat.label,
                                selected = s.liveCategory == cat.code,
                                onClick = { vm.filterLive(category = cat.code) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (visible.isEmpty()) {
                    EmptyState("Nenhum canal nesta categoria.", "📺")
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visible, key = { it.id }) { ch ->
                            LiveChannelCard(ch) {
                                /*
                                  CANAL SEM LINK DIRETO.

                                  Algumas emissoras (Globo, SBT, Record, Band,
                                  RedeTV!) não publicam HLS aberto: o sinal só
                                  existe no player oficial delas. Nesses casos
                                  não tentamos extrair nem contornar nada —
                                  abrimos a página oficial no navegador do
                                  aparelho, que é o que a emissora permite.
                                */
                                if (!ch.playable && ch.officialUrl.isNotBlank()) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(ch.officialUrl)),
                                        )
                                    }
                                } else {
                                    onPlay(ch)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Aviso de acesso restrito, com o motivo que o servidor informou. */
@Composable
private fun NoAccessBox(reason: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🔒", fontSize = 34.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                "TV ao vivo indisponível",
                color = MfColors.Text,
                fontFamily = MfDisplay,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when (reason) {
                    "sem_email" -> "Entre com uma conta para assistir aos canais ao vivo."
                    "privado" -> "Os canais ao vivo ainda não estão liberados para a sua conta."
                    else -> "Este recurso está em modo privado."
                },
                color = MfColors.TextMuted,
                fontFamily = MfSans,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LiveBadge() {
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MfColors.Red.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(MfColors.Red))
        Spacer(Modifier.width(5.dp))
        Text("AO VIVO", color = MfColors.Red, fontFamily = MfSans, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MfColors.BgCard)
            .border(1.dp, MfColors.Border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🔍", fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text("Buscar canal", color = MfColors.TextDim, fontFamily = MfSans, fontSize = 13.sp)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(color = MfColors.Text, fontFamily = MfSans, fontSize = 13.sp),
                    cursorBrush = SolidColor(MfColors.Red),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (value.isNotEmpty()) {
                Text(
                    "✕",
                    color = MfColors.TextMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onValueChange("") },
                )
            }
        }
    }
}

/**
 * Card de canal.
 *
 * O logo fica sobre um fundo escuro fixo porque muitos logos são PNG
 * transparente com texto branco — sobre o fundo do card eles sumiriam.
 */
@Composable
private fun LiveChannelCard(ch: LiveChannel, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MfColors.BgCard)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color(0xFF0E0E14)),
            contentAlignment = Alignment.Center,
        ) {
            if (ch.logo.isNotBlank()) {
                AsyncImage(
                    model = ch.logo,
                    contentDescription = ch.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                )
            } else {
                Text(
                    initials(ch.name),
                    color = MfColors.TextMuted,
                    fontFamily = MfDisplay,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(4.dp).clip(CircleShape).background(MfColors.Red))
                Spacer(Modifier.width(3.dp))
                Text("AO VIVO", color = Color.White, fontFamily = MfSans, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            }
            // Selo de canal que só abre no site oficial da emissora.
            if (!ch.playable) {
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("↗ site oficial", color = Color.White, fontFamily = MfSans, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            ch.name,
            color = MfColors.Text,
            fontFamily = MfSans,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

private fun initials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    return when {
        words.isEmpty() -> "TV"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> (words[0].take(1) + words[1].take(1)).uppercase()
    }
}
