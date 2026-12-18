import run.velixir.smartbotai.engine.*

private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (cond) println("  OK   $name") else { failures++; println("  FAIL $name ${if (detail.isNotEmpty()) "— $detail" else ""}") }
}

fun main() {
    println("== VisionText ==")
    check("norm remove acento e caixa", VisionText.norm("  Início  ") == "inicio")
    check("norm colapsa espaços", VisionText.norm("a   b") == "a b")
    check("containsAny acha termo", VisionText.containsAny("Pesquisar pessoas", listOf("pesquisar")))

    println("== ScreenDetector ==")
    check("login tem prioridade", ScreenDetector.detect(listOf("Entrar", "Senha", "Início")) == ScreenKind.LOGIN)
    check("desafio vira login", ScreenDetector.detect(listOf("Confirme que é você", "Início")) == ScreenKind.LOGIN)
    check("conversa detectada", ScreenDetector.detect(listOf("Mensagem...", "Enviar")) == ScreenKind.CHAT)
    check("perfil detectado", ScreenDetector.detect(listOf("Publicações", "Seguidores", "Seguindo")) == ScreenKind.PROFILE)
    check("inbox detectado", ScreenDetector.detect(listOf("Mensagens", "Solicitações")) == ScreenKind.INBOX)
    check("reels detectado", ScreenDetector.detect(listOf("Reels", "Pesquisar")) == ScreenKind.REELS)
    check("vazio = desconhecida", ScreenDetector.detect(emptyList()) == ScreenKind.UNKNOWN)

    println("== ElementFinder ==")
    val els = listOf(
        UiElement("Pesquisar", clickable = true),
        UiElement("Campo de busca", editable = true),
        UiElement("Desativado", clickable = true, enabled = false),
    )
    check("acha clicável", ElementFinder.findClickable(els, listOf("pesquisar"))?.label == "Pesquisar")
    check("ignora desabilitado", ElementFinder.findClickable(els, listOf("desativado")) == null)
    check("acha editável", ElementFinder.findEditable(els)?.label == "Campo de busca")

    println("== Planner ==")
    check("home em home conclui", Planner.next(TaskKind.OPEN_HOME, ScreenKind.HOME) == Action.DONE)
    check("home desconhecida abre app", Planner.next(TaskKind.OPEN_HOME, ScreenKind.UNKNOWN) == Action.OPEN_APP)
    check("login falha", Planner.next(TaskKind.OPEN_HOME, ScreenKind.LOGIN) == Action.FAIL)
    check("perfil em home busca", Planner.next(TaskKind.OPEN_PROFILE, ScreenKind.HOME) == Action.TAP_SEARCH)
    check("perfil em busca sem alvo digita", Planner.next(TaskKind.OPEN_PROFILE, ScreenKind.SEARCH, hasTarget = false) == Action.TYPE_TARGET)
    check("perfil em busca com alvo toca", Planner.next(TaskKind.OPEN_PROFILE, ScreenKind.SEARCH, hasTarget = true) == Action.TAP_PROFILE)
    check("dm em conversa sem msg digita", Planner.next(TaskKind.SEND_DM, ScreenKind.CHAT, hasMessage = false) == Action.TYPE_MESSAGE)
    check("dm em conversa com msg envia", Planner.next(TaskKind.SEND_DM, ScreenKind.CHAT, hasMessage = true) == Action.TAP_SEND)
    check("tentativas demais falha", Planner.next(TaskKind.OPEN_HOME, ScreenKind.HOME, attempts = 20) == Action.FAIL)
    check("tela inesperada volta", Planner.next(TaskKind.OPEN_REELS, ScreenKind.PROFILE) == Action.BACK)
    check("perfil com curtir/compartilhar continua perfil", ScreenDetector.detect(listOf("Publicações", "Curtir", "Compartilhar")) == ScreenKind.PROFILE)
    check("post sem perfil detecta post", ScreenDetector.detect(listOf("Curtir", "Comentar")) == ScreenKind.POST)
    check("compartilhar vira share sheet", ScreenDetector.detect(listOf("Compartilhar com")) == ScreenKind.SHARE_SHEET)
    check("atividade a partir do inicio toca atividade", Planner.next(TaskKind.OPEN_ACTIVITY, ScreenKind.HOME) == Action.TAP_ACTIVITY)
    check("comentario: 1o toca comentar", Planner.next(TaskKind.PREPARE_COMMENT, ScreenKind.POST, hasMessage = false, commented = false) == Action.TAP_COMMENT)
    check("comentario: 2o digita", Planner.next(TaskKind.PREPARE_COMMENT, ScreenKind.POST, hasMessage = false, commented = true) == Action.TYPE_MESSAGE)
    check("comentario: 3o conclui", Planner.next(TaskKind.PREPARE_COMMENT, ScreenKind.POST, hasMessage = true, commented = true) == Action.DONE)
    check("dm: 1o digita", Planner.next(TaskKind.SEND_DM, ScreenKind.CHAT, hasMessage = false, sent = false) == Action.TYPE_MESSAGE)
    check("dm: 2o envia", Planner.next(TaskKind.SEND_DM, ScreenKind.CHAT, hasMessage = true, sent = false) == Action.TAP_SEND)
    check("dm: 3o conclui", Planner.next(TaskKind.SEND_DM, ScreenKind.CHAT, hasMessage = true, sent = true) == Action.DONE)

    println("== Guard ==")
    val lim = Limits(minIntervalMs = 8000, maxPerHour = 3, maxPerDay = 5)
    check("primeira ação permitida", Guard.check(100_000, emptyList(), lim).allowed)
    check("intervalo bloqueia", !Guard.check(105_000, listOf(100_000), lim).allowed)
    check("intervalo informa espera", Guard.check(105_000, listOf(100_000), lim).waitMs == 3000L)
    check("após intervalo permite", Guard.check(108_000, listOf(100_000), lim).allowed)
    check("limite por hora bloqueia", !Guard.check(200_000, listOf(100_000, 120_000, 140_000), lim).allowed)
    check("limite por dia bloqueia", !Guard.check(4_000_000, listOf(100_000, 120_000, 140_000, 160_000, 180_000), lim).allowed)

    println("== Recovery ==")
    check("sem instagram = APP_MISSING", Recovery.classify(emptyList(), true, false, 0).kind == BlockerKind.APP_MISSING)
    check("sem acessibilidade = ACCESSIBILITY_OFF", Recovery.classify(emptyList(), false, true, 0).kind == BlockerKind.ACCESSIBILITY_OFF)
    check("captcha = CHALLENGE", Recovery.classify(listOf("Confirme que é você"), true, true, 0).kind == BlockerKind.CHALLENGE)
    check("login = LOGIN", Recovery.classify(listOf("Entrar", "Senha"), true, true, 0).kind == BlockerKind.LOGIN)
    check("offline = NO_CONNECTION", Recovery.classify(listOf("Sem conexão"), true, true, 0).kind == BlockerKind.NO_CONNECTION)
    check("rate limit = RATE_LIMIT", Recovery.classify(listOf("Tente novamente mais tarde"), true, true, 0).kind == BlockerKind.RATE_LIMIT)
    check("sem bloqueio = NONE", Recovery.classify(listOf("Início"), true, true, 0).kind == BlockerKind.NONE)
    check("rate limit espera 60s", Recovery.decide(Blocker(BlockerKind.RATE_LIMIT, "x", true), 0).waitMs == 60_000L)
    check("login pede usuário", Recovery.decide(Blocker(BlockerKind.LOGIN, "x", false), 0).action == RecoveryAction.ASK_USER)
    check("elemento ausente tenta voltar", Recovery.decide(Blocker(BlockerKind.ELEMENT_MISSING, "x", true), 1).action == RecoveryAction.BACK)
    check("elemento ausente no limite para", Recovery.decide(Blocker(BlockerKind.ELEMENT_MISSING, "x", true), 20).action == RecoveryAction.STOP)

    println("== SmartReply ==")
    val kb = KnowledgeBase(appName = "MovieFlix", features = "Filmes e séries", downloadLink = "https://movieflix.velixir.run")
    check("classifica preço", SmartReplyEngine.classify("Quanto custa a assinatura?") == Intent.PRICE)
    check("classifica download", SmartReplyEngine.classify("Como faço para baixar o app?") == Intent.DOWNLOAD)
    check("classifica reclamação", SmartReplyEngine.classify("Quero cancelar, isso é um golpe") == Intent.COMPLAINT)
    check("classifica saudação", SmartReplyEngine.classify("Oi, tudo bem?") == Intent.GREETING)
    check("reclamação pede humano", SmartReplyEngine.suggest("Quero reembolso", kb).needsHuman)
    check("download inclui link", SmartReplyEngine.suggest("quero baixar", kb).reply.contains("movieflix.velixir.run"))
    check("hashtags incluem base", SmartReplyEngine.suggestHashtags("Confira esse filme").contains("#MovieFlix"))
    check("hashtags sem duplicata", SmartReplyEngine.suggestHashtags("filme filme").size == SmartReplyEngine.suggestHashtags("filme filme").distinct().size)

    println()
    println("$checks verificações, $failures falhas")
    if (failures > 0) kotlin.system.exitProcess(1)
}
