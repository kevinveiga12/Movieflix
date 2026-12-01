package run.velixir.movieflix.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import run.velixir.movieflix.tv.data.Title
import run.velixir.movieflix.tv.ui.screens.TvAccountScreen
import run.velixir.movieflix.tv.ui.screens.TvAdminScreen
import run.velixir.movieflix.tv.ui.screens.TvCatalogScreen
import run.velixir.movieflix.tv.ui.screens.TvDetailScreen
import run.velixir.movieflix.tv.ui.screens.TvEmbedPlayer
import run.velixir.movieflix.tv.ui.screens.TvFavoritesScreen
import run.velixir.movieflix.tv.ui.screens.TvGenresScreen
import run.velixir.movieflix.tv.ui.screens.TvHistoryScreen
import run.velixir.movieflix.tv.ui.screens.TvHomeScreen
import run.velixir.movieflix.tv.ui.screens.TvLoginScreen
import run.velixir.movieflix.tv.ui.screens.TvLiveScreen
import run.velixir.movieflix.tv.ui.screens.TvCardScreen
import run.velixir.movieflix.tv.ui.screens.TvPlansScreen
import run.velixir.movieflix.tv.ui.screens.TvPixScreen
import run.velixir.movieflix.tv.ui.screens.TvPlayerScreen
import run.velixir.movieflix.tv.ui.screens.TvProfilesScreen
import run.velixir.movieflix.tv.ui.screens.TvSearchScreen
import run.velixir.movieflix.tv.ui.screens.TvSettingsScreen
import run.velixir.movieflix.tv.ui.screens.TvSidebar
import run.velixir.movieflix.tv.ui.screens.TvUpdateScreen
import run.velixir.movieflix.tv.ui.theme.MfColors
import run.velixir.movieflix.tv.ui.theme.MovieFlixTheme
import run.velixir.movieflix.tv.update.UpdateDialog
import run.velixir.movieflix.tv.update.UpdateKeyRouter
import run.velixir.movieflix.tv.update.UpdateManager

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gancho de captura: `adb shell am start -n ... --es mf_route plans`.
        val initialRoute = intent?.getStringExtra("mf_route")
        // URL opcional para a rota de diagnóstico do player (captura no CI).
        val intentUrl = intent?.getStringExtra("mf_url")
        // Tipo do título na rota de diagnóstico de detalhes (captura no CI).
        val intentSeries = intent?.getStringExtra("mf_type") == "tv"
        setContent {
            MovieFlixTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MfColors.Bg),
                ) {
                    MovieFlixTvApp(
                        initialRoute = initialRoute,
                        intentUrl = intentUrl,
                        intentSeries = intentSeries,
                    )
                }
            }
        }
    }
}

sealed interface TvRoute {
    data object Home : TvRoute
    data object Movies : TvRoute
    data object Series : TvRoute
    /** TV AO VIVO — módulo independente, liberado pelo servidor. */
    data object LiveTv : TvRoute
    data object Genres : TvRoute
    data object Search : TvRoute
    data object Favorites : TvRoute
    data object History : TvRoute
    data object Plans : TvRoute
    data object Pix : TvRoute

    /**
     * Pagamento com cartão.
     *
     * Carrega os dados do pedido porque a tela de cartão precisa mostrar o que
     * está sendo cobrado antes de o cliente digitar 16 dígitos no D-pad — e
     * porque o `cardCharge` do ViewModel pode estar vazio (a cobrança ainda não
     * aconteceu).
     */
    data class Card(
        val planCode: String,
        val period: String,
        val planName: String,
        val periodLabel: String,
        val amountLabel: String,
    ) : TvRoute
    data object Account : TvRoute
    data object Profiles : TvRoute
    data object Settings : TvRoute

    /**
     * Página de atualização — uma TELA, não uma sobreposição.
     *
     * O cliente pediu explicitamente que a atualização não abrisse por cima do
     * MovieFlix, e sim uma página própria para onde o app redireciona. Como
     * rota, ela usa o foco normal do Compose (o mesmo que já funciona no resto
     * do app), então o D-pad alcança o botão "Atualizar" sem tratador global.
     */
    data object Update : TvRoute
    data object Admin : TvRoute
    data object Login : TvRoute
    data class Detail(val title: Title) : TvRoute
    data class Player(val title: Title, val season: Int?, val episode: Int?) : TvRoute

    /** Diagnóstico do embed: abre o provedor direto, sem login (só para o CI). */
    data class EmbedDiag(val url: String) : TvRoute
}

@Composable
fun MovieFlixTvApp(
    vm: TvViewModel = viewModel(),
    initialRoute: String? = null,
    intentUrl: String? = null,
    intentSeries: Boolean = false,
) {
    var route by remember { mutableStateOf<TvRoute>(TvRoute.Home) }
    val s by vm.state.collectAsState()
    /**
     * Tela do título de onde a pessoa tentou assistir sem estar logada.
     *
     * Depois do login, ela volta para cá em vez de cair no menu de conta — é o
     * que faz o fluxo "sem login → login → assistir" não perder o filme que a
     * pessoa tinha escolhido.
     */
    var afterLogin by remember { mutableStateOf<TvRoute?>(null) }

    /*
      ── BOTÃO VOLTAR INTELIGENTE ────────────────────────────────────────────

      De onde a tela de detalhes foi aberta. Voltar devolve a pessoa à MESMA
      lista (Filmes, Séries, Categorias, Busca, Favoritos, Histórico, Início) —
      e a memória de foco (TvFocusMemory) restaura a posição e o card
      selecionado. Antes, voltar de um título caía sempre na tela inicial.
    */
    var detailOrigin by remember { mutableStateOf<TvRoute>(TvRoute.Home) }

    /** Abre um título lembrando de qual tela ele veio, para o Voltar acertar. */
    fun openDetail(t: Title, from: TvRoute) {
        detailOrigin = from
        route = TvRoute.Detail(t)
    }
    // Detalhe pedido pela rota de diagnóstico (captura no CI). O título é
    // resolvido no catálogo e a navegação segue pela rota REAL (TvRoute.Detail),
    // com o menu lateral — igual ao que o usuário vê ao clicar num card.
    var pendingDetail by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    // Evita repetir a busca na API a cada recomposição quando o id não está no
    // primeiro lote do catálogo (a rota é só para captura no CI).
    var detailTried by remember { mutableStateOf(false) }

    /*
      ── ATUALIZADOR INTEGRADO (item 12) ──────────────────────────────────────

      Ao abrir o app, consultamos o manifesto de versões. Se houver uma versão
      mais nova, mostramos a janela por cima de tudo.

      A checagem é silenciosa em caso de falha: sem rede, o app abre normalmente
      e o usuário assiste. Nunca bloqueia o catálogo por causa de uma consulta
      de versão.

      `BuildConfig.VERSION_CODE` é o versionCode REAL do APK instalado — é o que
      o Android usa para aceitar (ou recusar) a instalação por cima. Comparar
      por ele evita o bug clássico de "1.0.10 < 1.0.9" em comparação de string.
    */
    var updateManifest by remember { mutableStateOf<UpdateManager.Manifest?>(null) }
    /*
      A janela de atualização foi dispensada nesta sessão (NÃO, DEPOIS).
      Enquanto for `false` e houver versão nova, a janela aparece por cima do
      app — é o comportamento pedido: "a janela deve aparecer automaticamente
      quando houver atualização disponível".
    */
    var updateDismissed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val m = UpdateManager.check(BuildConfig.API_BASE_URL)
        updateManifest = m
        /*
          NÃO redireciona mais para uma rota: a atualização é uma JANELA
          centralizada sobre o app (ver o `UpdateDialog` no fim deste Box).
          Sem versão nova, nada aparece — o app abre normalmente.
        */
    }

    /*
      TV AO VIVO — pergunta ao servidor se esta conta pode ver.

      Roda quando a sessão aparece (login) e quando ela muda. Sem sessão, o
      ViewModel já marca `liveAllowed = false` e a aba não é desenhada.

      Isto é só a interface: quem protege de verdade são as rotas
      `/api/live-tv/...`, que devolvem 403 sem autorização.
    */
    LaunchedEffect(s.loggedIn, s.email) {
        vm.checkLiveAccess()
    }

    // Rota inicial vinda do intent (captura no CI).
    LaunchedEffect(initialRoute, s.movies.isNotEmpty()) {
        when (initialRoute) {
            "plans" -> route = TvRoute.Plans
            "account" -> route = TvRoute.Account
            "admin" -> route = TvRoute.Admin
            /*
             * TV AO VIVO por rota direta.
             *
             * Existe para a captura no CI poder abrir a aba sem depender de
             * clicar no menu — o índice do item "TV ao vivo" muda conforme o
             * servidor libera ou não a aba, e coordenada fixa já errou antes.
             *
             * A rota NÃO contorna a autorização: a tela chama
             * `loadLiveChannels()`, e as rotas `/api/live-tv/...` devolvem 403
             * sem permissão. Aqui só se pula a navegação, não a checagem.
             */
            "livetv" -> route = TvRoute.LiveTv
            "player" -> s.movies.firstOrNull()?.let { route = TvRoute.Player(it, null, null) }
            "embed" -> route = TvRoute.EmbedDiag(
                intentUrl ?: "https://myembed.biz/filme/1292035",
            )
            "detail" -> {
                val id = intentUrl?.toLongOrNull()
                if (id != null) pendingDetail = id to intentSeries
            }
        }
    }

    // Resolve o detalhe pedido: procura no catálogo em memória; se não achar,
    // busca na API e tenta de novo quando o catálogo crescer.
    LaunchedEffect(pendingDetail, s.movies, s.series) {
        val p = pendingDetail ?: return@LaunchedEffect
        val found = (s.movies + s.series).firstOrNull { it.tmdbId == p.first }
        if (found != null) {
            route = TvRoute.Detail(found)
            pendingDetail = null
        } else if (!detailTried) {
            detailTried = true
            vm.loadTitle(p.first, p.second)
        }
    }

    LaunchedEffect(s.toast) {
        if (s.toast != null) {
            kotlinx.coroutines.delay(2500)
            vm.clearToast()
        }
    }

    // Botão Voltar do controle: sobe um nível, nunca fecha o app de repente.
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                /*
                  A janela de atualização registra seu tratador em
                  `UpdateKeyRouter` enquanto existe. Com um tratador registrado,
                  `dispatch` consome TODA tecla na raiz — o MovieFlix de trás não
                  recebe nada. Sem janela aberta, `dispatch` devolve false e a
                  tecla segue o caminho normal do Compose, então o D-pad navega
                  as telas como sempre.
                */
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                UpdateKeyRouter.dispatch(ev.key)
            }
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown || ev.key != Key.Back) return@onKeyEvent false
                when (val r = route) {
                    is TvRoute.Player -> { route = TvRoute.Detail(r.title); true }
                    /*
                      Voltar do detalhe devolve à lista de ORIGEM (não à tela
                      inicial). A posição e o card são restaurados pela memória
                      de foco da própria lista.
                    */
                    is TvRoute.Detail -> { route = detailOrigin; true }
                    TvRoute.Login -> { route = TvRoute.Account; true }
                    TvRoute.Home -> false
                    else -> { route = TvRoute.Home; true }
                }
            },
    ) {
        when (val r = route) {
            is TvRoute.Player -> {
                /*
                  Sem login não existe player.

                  Antes, tentar assistir sem conta abria a tela do player e só
                  depois mostrava "Entre na sua conta para assistir", sem levar a
                  lugar nenhum. Agora cai direto no login, que é exatamente o que o
                  usuário pediu. Depois de entrar, onDone devolve a pessoa à tela
                  do título de onde ela veio (não a um menu qualquer).
                */
                if (!s.loggedIn) {
                    LaunchedEffect(r.title.tmdbId, r.season, r.episode) {
                        // Guarda o PLAYER (não a tela do título): depois de entrar,
                        // a pessoa cai direto no filme que escolheu, tocando.
                        afterLogin = TvRoute.Player(r.title, r.season, r.episode)
                        route = TvRoute.Login
                    }
                } else {
                    TvPlayerScreen(
                        vm, r.title, r.season, r.episode,
                        onBack = { route = TvRoute.Detail(r.title) },
                        // Sessão caiu com o player aberto (token expirado, logout
                        // em outro aparelho): sai do player e vai ao login, e
                        // depois de entrar volta direto ao filme.
                        onLoginRequired = {
                            afterLogin = TvRoute.Player(r.title, r.season, r.episode)
                            route = TvRoute.Login
                        },
                        /*
                          TROCA DE EPISÓDIO (botões anterior/próximo e avanço
                          automático).

                          O player só PEDE a troca; quem navega é esta tela, que
                          já é dona da rota. `replace` não existe aqui — a pilha
                          é uma variável só, então a troca simplesmente substitui
                          a rota atual, sem empilhar telas.
                        */
                        onEpisodeChange = { s, e ->
                            route = TvRoute.Player(r.title, s, e)
                        },
                    )
                }
            }

            is TvRoute.EmbedDiag -> Box(Modifier.fillMaxSize()) {
                TvEmbedPlayer(r.url, onBack = { route = TvRoute.Home })
            }

            else -> Row(Modifier.fillMaxSize()) {
                val currentKey = when (r) {
                    TvRoute.Home -> "home"
                    TvRoute.Movies -> "movies"
                    TvRoute.Series -> "series"
                    TvRoute.LiveTv -> "livetv"
                    TvRoute.Genres -> "genres"
                    TvRoute.Search -> "search"
                    TvRoute.Favorites -> "favorites"
                    TvRoute.History -> "history"
                    TvRoute.Plans -> "plans"
                    TvRoute.Account, TvRoute.Login -> "account"
                    TvRoute.Profiles -> "profiles"
                    TvRoute.Settings -> "settings"
                    TvRoute.Update -> "update"
                    TvRoute.Admin -> "admin"
                    is TvRoute.Detail -> "home"
                    else -> "home"
                }

                TvSidebar(currentKey, { key ->
                    route = when (key) {
                        "movies" -> TvRoute.Movies
                        "series" -> TvRoute.Series
                        "livetv" -> TvRoute.LiveTv
                        "genres" -> TvRoute.Genres
                        "search" -> TvRoute.Search
                        "favorites" -> TvRoute.Favorites
                        "history" -> TvRoute.History
                        "plans" -> TvRoute.Plans
                        "profiles" -> if (s.loggedIn) TvRoute.Profiles else TvRoute.Login
                        "settings" -> TvRoute.Settings
                        "update" -> TvRoute.Update
                        "admin" -> TvRoute.Admin
                        "account" -> if (s.loggedIn) TvRoute.Account else TvRoute.Login
                        else -> TvRoute.Home
                    }
                }, s.email, s.isAdmin, s.liveAllowed)

                Box(Modifier.weight(1f)) {
                    when (r) {
                        TvRoute.Home -> TvHomeScreen(
                            vm,
                            onOpen = { openDetail(it, TvRoute.Home) },
                            onLoginRequired = {
                                // Assistir sem sessão → login imediato.
                                afterLogin = TvRoute.Home
                                route = TvRoute.Login
                            },
                        )
                        TvRoute.Movies -> TvCatalogScreen(vm, "movie") { openDetail(it, TvRoute.Movies) }
                        TvRoute.Series -> TvCatalogScreen(vm, "tv") { openDetail(it, TvRoute.Series) }
                        TvRoute.LiveTv -> TvLiveScreen(vm)
                        TvRoute.Genres -> TvGenresScreen(vm) { openDetail(it, TvRoute.Genres) }
                        TvRoute.Search -> TvSearchScreen(vm) { openDetail(it, TvRoute.Search) }
                        TvRoute.Favorites -> TvFavoritesScreen(vm) { openDetail(it, TvRoute.Favorites) }
                        TvRoute.History -> TvHistoryScreen(vm) { openDetail(it, TvRoute.History) }
                        TvRoute.Plans -> TvPlansScreen(
                            vm,
                            onOpenPix = { route = TvRoute.Pix },
                            onOpenCard = { pc, pd, pn, pl, am ->
                                route = TvRoute.Card(pc, pd, pn, pl, am)
                            },
                        )
                        TvRoute.Pix -> TvPixScreen(vm) { route = TvRoute.Plans }
                        is TvRoute.Card -> TvCardScreen(
                            vm = vm,
                            planCode = r.planCode,
                            period = r.period,
                            planName = r.planName,
                            periodLabel = r.periodLabel,
                            amountLabel = r.amountLabel,
                            onBack = { route = TvRoute.Plans },
                        )
                        TvRoute.Account -> TvAccountScreen(vm) { route = TvRoute.Login }
                        TvRoute.Profiles -> TvProfilesScreen(vm) { route = TvRoute.Login }
                        TvRoute.Settings -> TvSettingsScreen(vm)
                        TvRoute.Update -> TvUpdateScreen(
                            manifest = updateManifest,
                            onContinue = { route = TvRoute.Home },
                        )
                        TvRoute.Admin -> TvAdminScreen(vm)
                        TvRoute.Login -> TvLoginScreen(vm) {
                            // Volta para o título de onde veio, quando houve
                            // tentativa de assistir sem sessão.
                            route = afterLogin ?: TvRoute.Account
                            afterLogin = null
                        }
                        is TvRoute.Detail -> TvDetailScreen(
                            vm, r.title,
                            onPlay = { season, episode ->
                                if (s.loggedIn) {
                                    route = TvRoute.Player(r.title, season, episode)
                                } else {
                                    // Sem sessão o botão "Assistir" leva ao login,
                                    // e não ao player. Depois de entrar, volta
                                    // DIRETO ao player do título escolhido.
                                    afterLogin = TvRoute.Player(r.title, season, episode)
                                    route = TvRoute.Login
                                }
                            },
                            onBack = { route = detailOrigin },
                            /*
                              Abrir um título relacionado NÃO muda a origem: o
                              Voltar continua devolvendo à lista de onde a
                              pessoa veio, não a um detalhe anterior.
                            */
                            onOpen = { openDetail(it, detailOrigin) },
                        )
                        else -> {}
                    }

                    if (s.toast != null) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(24.dp)
                                .background(MfColors.BgHover, RoundedCornerShape(10.dp))
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                        ) {
                            Text(s.toast!!, color = MfColors.Text, fontSize = 14.sp)
                        }
                    }
                }
            }
        }

        /*
          ── JANELA DE NOVA ATUALIZAÇÃO ──────────────────────────────────────

          Quando existe versão nova, uma janela centralizada aparece sobre o
          MovieFlix. O foco inicial fica no botão SIM, ATUALIZAR; a seta para a
          direita leva a NÃO, DEPOIS; o OK aciona o botão em foco. A janela
          consome as teclas enquanto existe (não trava a navegação, mas também
          não deixa o controle vazar para o app de trás).

          "NÃO, DEPOIS" fecha a janela e libera o uso normal do app. A página
          do menu lateral ("Atualizar") continua existindo para quem quiser
          atualizar depois.
        */
        val m = updateManifest
        if (m != null && !updateDismissed && UpdateManager.isNewer(m, BuildConfig.VERSION_CODE)) {
            UpdateDialog(
                manifest = m,
                installedVersion = BuildConfig.VERSION_NAME,
                onDismiss = { updateDismissed = true },
            )
        }
    }
}
