import run.velixir.socialbotpro.local.*

/**
 * Testes JVM da lógica PURA do modo INSTAGRAM LOCAL.
 * Compilado com kotlinc (sem Android SDK) por scripts/test-socialbot-local.sh.
 */
private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (cond) {
        println("  OK   $name")
    } else {
        failures++
        println("  FAIL $name ${if (detail.isNotEmpty()) "— $detail" else ""}")
    }
}

fun main() {
    println("== LocalText ==")
    check("norm remove acento e caixa", LocalText.norm("  Início  ") == "inicio")
    check("norm colapsa espaços", LocalText.norm("a   b") == "a b")
    check("containsAny acha termo", LocalText.containsAny("Pesquisar pessoas", listOf("pesquisar")))

    println("== LocalScreenDetector ==")
    check("login tem prioridade", LocalScreenDetector.detect(listOf("Entrar", "Senha", "Início")) == LocalScreen.LOGIN)
    check("conversa detectada", LocalScreenDetector.detect(listOf("Mensagem...", "Enviar")) == LocalScreen.CONVERSA)
    check("perfil detectado", LocalScreenDetector.detect(listOf("Publicações", "Seguidores", "Seguindo")) == LocalScreen.PERFIL)
    check("lista de mensagens", LocalScreenDetector.detect(listOf("Mensagens", "Solicitações")) == LocalScreen.LISTA_MENSAGENS)
    check("pesquisa detectada", LocalScreenDetector.detect(listOf("Pesquisar", "Recentes")) == LocalScreen.PESQUISA)
    check("inicio detectado", LocalScreenDetector.detect(listOf("Início", "Reels")) == LocalScreen.INICIO)
    check("vazio = desconhecida", LocalScreenDetector.detect(emptyList()) == LocalScreen.DESCONHECIDA)

    println("== LocalGuard ==")
    val lim = LocalLimits(minIntervalMs = 8_000, maxPerHour = 3, maxPerDay = 5)
    val now = 1_000_000_000L
    check("primeira ação permitida", LocalGuard.check(now, emptyList(), lim).allowed)
    check("intervalo mínimo bloqueia", !LocalGuard.check(now + 1_000, listOf(now), lim).allowed)
    check("intervalo mínimo informa espera", LocalGuard.check(now + 1_000, listOf(now), lim).waitMs == 7_000L)
    check("após intervalo permitido", LocalGuard.check(now + 9_000, listOf(now), lim).allowed)
    val three = listOf(now - 30_000, now - 20_000, now - 10_000)
    check("teto por hora bloqueia", !LocalGuard.check(now, three, lim).allowed)
    val five = listOf(now - 5_000_000, now - 4_000_000, now - 3_000_000, now - 2_000_000, now - 1_000_000)
    check("teto por dia bloqueia", !LocalGuard.check(now, five, lim).allowed)

    println("== LocalPlanner ==")
    check("OPEN_HOME em INICIO conclui", LocalPlanner.next(LocalTaskType.OPEN_HOME, LocalScreen.INICIO) == LocalAction.CONCLUIR)
    check("OPEN_HOME em DESCONHECIDA abre app", LocalPlanner.next(LocalTaskType.OPEN_HOME, LocalScreen.DESCONHECIDA) == LocalAction.ABRIR_APP)
    check("OPEN_PROFILE em INICIO toca pesquisar", LocalPlanner.next(LocalTaskType.OPEN_PROFILE, LocalScreen.INICIO) == LocalAction.TOCAR_PESQUISAR)
    check("OPEN_PROFILE em PESQUISA sem alvo digita", LocalPlanner.next(LocalTaskType.OPEN_PROFILE, LocalScreen.PESQUISA, hasTarget = false) == LocalAction.DIGITAR_USUARIO)
    check("OPEN_PROFILE em PESQUISA com alvo toca perfil", LocalPlanner.next(LocalTaskType.OPEN_PROFILE, LocalScreen.PESQUISA, hasTarget = true) == LocalAction.TOCAR_PERFIL)
    check("OPEN_PROFILE em PERFIL conclui", LocalPlanner.next(LocalTaskType.OPEN_PROFILE, LocalScreen.PERFIL) == LocalAction.CONCLUIR)
    check("SEND_DM em CONVERSA sem msg digita", LocalPlanner.next(LocalTaskType.SEND_DM, LocalScreen.CONVERSA, hasMessage = false) == LocalAction.DIGITAR_MENSAGEM)
    check("SEND_DM em CONVERSA com msg envia", LocalPlanner.next(LocalTaskType.SEND_DM, LocalScreen.CONVERSA, hasMessage = true) == LocalAction.TOCAR_ENVIAR)
    check("LOGIN sempre falha", LocalPlanner.next(LocalTaskType.OPEN_HOME, LocalScreen.LOGIN) == LocalAction.FALHAR)
    check("muitas tentativas falha", LocalPlanner.next(LocalTaskType.OPEN_HOME, LocalScreen.INICIO, attempts = 13) == LocalAction.FALHAR)
    check("descrição de falha em LOGIN", LocalPlanner.describeFailure(LocalScreen.LOGIN, 1).contains("login"))

    println("== Novas tarefas locais ==")
    check("FOLLOW em PERFIL toca seguir", LocalPlanner.next(LocalTaskType.FOLLOW, LocalScreen.PERFIL) == LocalAction.TOCAR_SEGUIR)
    check("UNFOLLOW em PERFIL toca seguindo", LocalPlanner.next(LocalTaskType.UNFOLLOW, LocalScreen.PERFIL) == LocalAction.TOCAR_DEIXAR_SEGUIR)
    check("LIKE_POST em PUBLICACAO curte", LocalPlanner.next(LocalTaskType.LIKE_POST, LocalScreen.PUBLICACAO) == LocalAction.TOCAR_CURTIR)
    check("LIKE_STORY em STORY curte", LocalPlanner.next(LocalTaskType.LIKE_STORY, LocalScreen.STORY) == LocalAction.TOCAR_CURTIR)
    check("COMMENT em PUBLICACAO sem texto comenta", LocalPlanner.next(LocalTaskType.COMMENT, LocalScreen.PUBLICACAO, hasMessage = false) == LocalAction.TOCAR_COMENTAR)
    check("COMMENT em PUBLICACAO com texto publica", LocalPlanner.next(LocalTaskType.COMMENT, LocalScreen.PUBLICACAO, hasMessage = true) == LocalAction.TOCAR_PUBLICAR)
    check("PUBLICACAO detectada", LocalScreenDetector.detect(listOf("Curtir", "Comentar")) == LocalScreen.PUBLICACAO)
    check("STORY detectado", LocalScreenDetector.detect(listOf("Seu story", "Enviar mensagem")) == LocalScreen.STORY)

    println("== Novas telas e tarefas 2.0 ==")
    check("SEGUIDORES detectado", LocalScreenDetector.detect(listOf("Seguidores", "Seguindo")) == LocalScreen.SEGUIDORES)
    check("SEGUINDO detectado", LocalScreenDetector.detect(listOf("Seguindo", "Contas seguidas")) == LocalScreen.SEGUINDO)
    check("ATIVIDADE detectada", LocalScreenDetector.detect(listOf("Sua atividade", "Tempo de uso")) == LocalScreen.ATIVIDADE)
    check("NOTIFICACOES detectadas", LocalScreenDetector.detect(listOf("Notificações", "Atividade recente")) == LocalScreen.NOTIFICACOES)
    check("OPEN_FOLLOWERS em PERFIL toca seguidores", LocalPlanner.next(LocalTaskType.OPEN_FOLLOWERS, LocalScreen.PERFIL) == LocalAction.TOCAR_SEGUIDORES)
    check("OPEN_FOLLOWERS em SEGUIDORES conclui", LocalPlanner.next(LocalTaskType.OPEN_FOLLOWERS, LocalScreen.SEGUIDORES) == LocalAction.CONCLUIR)
    check("OPEN_FOLLOWING em PERFIL toca seguindo", LocalPlanner.next(LocalTaskType.OPEN_FOLLOWING, LocalScreen.PERFIL) == LocalAction.TOCAR_SEGUINDO)
    check("OPEN_ACTIVITY em PERFIL toca atividade", LocalPlanner.next(LocalTaskType.OPEN_ACTIVITY, LocalScreen.PERFIL) == LocalAction.TOCAR_ATIVIDADE)
    check("OPEN_NOTIFICATIONS em INICIO toca notificacoes", LocalPlanner.next(LocalTaskType.OPEN_NOTIFICATIONS, LocalScreen.INICIO) == LocalAction.TOCAR_NOTIFICACOES)
    check("OPEN_EXPLORE em INICIO toca explorar", LocalPlanner.next(LocalTaskType.OPEN_EXPLORE, LocalScreen.INICIO) == LocalAction.TOCAR_EXPLORAR)
    check("OPEN_REELS em INICIO toca reels", LocalPlanner.next(LocalTaskType.OPEN_REELS, LocalScreen.INICIO) == LocalAction.TOCAR_REELS)
    check("OPEN_SEARCH em PESQUISA conclui", LocalPlanner.next(LocalTaskType.OPEN_SEARCH, LocalScreen.PESQUISA) == LocalAction.CONCLUIR)

    println("== ProfileParser ==")
    check("parseCount 1.234", ProfileParser.parseCount("1.234") == 1234)
    check("parseCount 1,2 mil", ProfileParser.parseCount("1,2 mil") == 1200)
    check("parseCount 12,5K", ProfileParser.parseCount("12,5K") == 12500)
    check("parseCount 3M", ProfileParser.parseCount("3M") == 3000000)
    check("parseCount invalido", ProfileParser.parseCount("abc") == null)
    val snap = ProfileParser.parse(listOf("@movieflix", "MovieFlix", "1.234 seguidores", "567 seguindo", "89 publicações"))
    check("perfil username", snap.username == "movieflix")
    check("perfil followers", snap.followers == 1234)
    check("perfil following", snap.following == 567)
    check("perfil posts", snap.posts == 89)
    val snap2 = ProfileParser.parse(listOf("1.234", "seguidores", "567", "seguindo"))
    check("perfil numero no no anterior", snap2.followers == 1234 && snap2.following == 567)
    check("perfil sem dados nao inventa", ProfileParser.parse(listOf("Início", "Reels")).followers == null)

    println("== FollowerListParser ==")
    val fl = FollowerListParser.parse(listOf("joao.silva", "@Maria_2", "Seguir", "12345", "ana", "joao.silva"))
    check("lista extrai usuarios", fl == listOf("joao.silva", "maria_2", "ana"))
    check("lista ignora reservados", !fl.contains("seguir"))

    println("== FollowerDiffCalculator ==")
    val d = FollowerDiffCalculator.diff(listOf("a", "b"), listOf("b", "c", "d"), listOf("b", "c"))
    check("novos seguidores", d.newFollowers == listOf("c", "d"))
    check("perdidos", d.lostFollowers == listOf("a"))
    check("nao seguem de volta", d.notFollowingBack == listOf("d"))
    check("mutuos", d.mutual == listOf("b", "c"))

    println("== MessageTemplateRenderer ==")
    check("render nome e usuario", MessageTemplateRenderer.render("Oi {nome}, @{usuario}!", "Ana", "ana") == "Oi Ana, @ana!")
    check("render sem nome remove variavel", MessageTemplateRenderer.render("Oi {nome}!", null, "ana") == "Oi !")
    check("render @usuario", MessageTemplateRenderer.render("Oi {@usuario}", null, "ana") == "Oi @ana")

    println("== ReportCalculator ==")
    val rows = listOf(
        ReportCalculator.LogRow(1000, "FOLLOW", "SUCESSO"),
        ReportCalculator.LogRow(2000, "FOLLOW", "ERRO"),
        ReportCalculator.LogRow(3000, "LIKE_POST", "SUCESSO"),
    )
    val st = ReportCalculator.stats(rows, 0, 5000)
    check("stats total", st.total == 3)
    check("stats sucesso", st.success == 2)
    check("stats falhas", st.failures == 1)
    check("stats taxa", st.successRate == 66)
    check("stats por acao", st.byAction["FOLLOW"] == 2)
    check("stats vazio", ReportCalculator.stats(emptyList(), 0, 5000).successRate == 0)
    check("serie diaria 7", ReportCalculator.dailySeries(rows, 10 * 86_400_000L, 7).size == 7)

    println("== LocalLimitsPresets ==")
    check("preset conservador", LocalLimitsPresets.byName("conservador").maxPerHour == 10)
    check("preset padrao", LocalLimitsPresets.byName("x").maxPerHour == 20)

    println("== Motor de automações 2.1 ==")
    val items = listOf(
        AutomationItem(id = 1, automationId = 1, position = 1, targetUsername = "a", status = ItemStatus.CONCLUIDA),
        AutomationItem(id = 2, automationId = 1, position = 2, targetUsername = "b", status = ItemStatus.FALHA),
        AutomationItem(id = 3, automationId = 1, position = 3, targetUsername = "c", status = ItemStatus.PENDENTE),
    )
    val prog = AutomationProgressCalculator.compute(items, AutomationState.EXECUTANDO)
    check("progresso total", prog.total == 3)
    check("progresso concluidas", prog.done == 1)
    check("progresso falhas", prog.failed == 1)
    check("progresso pendentes", prog.pending == 1)
    check("progresso percentual", prog.percent == 66)
    check("progresso proximo alvo", prog.currentTarget == "c")
    check("progresso pausado informa retomar", AutomationProgressCalculator.compute(items, AutomationState.PAUSADA).nextStep.contains("Retomar"))

    check("bloqueio login detectado", ScreenMonitor.detectBlocker(LocalScreen.LOGIN, listOf("Entrar")).kind == BlockerKind.LOGIN)
    check("bloqueio desafio detectado", ScreenMonitor.detectBlocker(LocalScreen.INICIO, listOf("Confirme que é você")).kind == BlockerKind.DESAFIO_SEGURANCA)
    check("desafio nao e recuperavel", !ScreenMonitor.detectBlocker(LocalScreen.INICIO, listOf("Captcha")).recoverable)
    check("sem conexao detectado", ScreenMonitor.detectBlocker(LocalScreen.INICIO, listOf("Sem conexão")).kind == BlockerKind.SEM_CONEXAO)
    check("sem bloqueio", ScreenMonitor.detectBlocker(LocalScreen.INICIO, listOf("Início")).kind == BlockerKind.NENHUM)
    check("carregando detectado", ScreenMonitor.isLoading(listOf("Carregando")))
    check("tela esperada interacao", ScreenMonitor.isExpectedScreen(AutomationType.INTERACT, LocalScreen.PERFIL))
    check("tela inesperada mensagem", !ScreenMonitor.isExpectedScreen(AutomationType.MESSAGE, LocalScreen.REELS))

    val bLogin = Blocker(BlockerKind.LOGIN, "login", recoverable = false)
    check("recuperacao pausa em login", RecoveryPolicy.decide(bLogin, 0, LocalScreen.LOGIN).action == RecoveryAction.PAUSAR)
    val bNet = Blocker(BlockerKind.SEM_CONEXAO, "sem rede", recoverable = true)
    check("recuperacao volta e tenta", RecoveryPolicy.decide(bNet, 0, LocalScreen.INICIO).action == RecoveryAction.VOLTAR_E_TENTAR)
    check("recuperacao esgota e falha", RecoveryPolicy.decide(bNet, 2, LocalScreen.INICIO).action == RecoveryAction.FALHAR_ITEM)
    check("sem bloqueio continua", RecoveryPolicy.decide(Blocker(BlockerKind.NENHUM, "", false), 0, LocalScreen.INICIO).action == RecoveryAction.CONTINUAR)

    check("verifica follow confirmado", ActionVerifier.confirmed(LocalTaskType.FOLLOW, listOf("Seguir"), listOf("Seguindo")))
    check("verifica follow nao confirmado", !ActionVerifier.confirmed(LocalTaskType.FOLLOW, listOf("Seguir"), listOf("Seguir")))
    check("verifica curtida confirmada", ActionVerifier.confirmed(LocalTaskType.LIKE_POST, listOf("Curtir"), listOf("Curtido")))
    check("verifica envio confirmado", ActionVerifier.confirmed(LocalTaskType.SEND_DM, listOf("Oi"), listOf("Enviado")))

    val cfg = AutomationConfig(id = 1, name = "Teste", type = AutomationType.INTERACT)
    check("planner interacao sem msg curte", AutomationPlanner.taskTypeFor(AutomationType.INTERACT, AutomationItem(automationId = 1, position = 1)) == LocalTaskType.LIKE_POST)
    check("planner interacao com msg comenta", AutomationPlanner.taskTypeFor(AutomationType.INTERACT, AutomationItem(automationId = 1, position = 1, message = "oi")) == LocalTaskType.COMMENT)
    check("planner mensagem envia dm", AutomationPlanner.taskTypeFor(AutomationType.MESSAGE, AutomationItem(automationId = 1, position = 1)) == LocalTaskType.SEND_DM)
    check("planner seguidores abre seguidores", AutomationPlanner.taskTypeFor(AutomationType.FOLLOWERS, AutomationItem(automationId = 1, position = 1)) == LocalTaskType.OPEN_FOLLOWERS)
    check("planner seguidores following", AutomationPlanner.taskTypeFor(AutomationType.FOLLOWERS, AutomationItem(automationId = 1, position = 1, contentRef = "following")) == LocalTaskType.OPEN_FOLLOWING)
    check("ordem lista preserva", AutomationPlanner.order(items, "lista").map { it.id } == listOf(1L, 2L, 3L))
    check("ordem aleatoria mantem itens", AutomationPlanner.order(items, "aleatoria", 42).map { it.id }.toSet() == setOf(1L, 2L, 3L))
    check("ordem aleatoria deterministica", AutomationPlanner.order(items, "aleatoria", 42).map { it.id } == AutomationPlanner.order(items, "aleatoria", 42).map { it.id })

    val evRows = listOf(
        AutomationEventRow(1000, 1, "A", "FOLLOW", "SUCESSO", null, 500, 0),
        AutomationEventRow(2000, 1, "A", "FOLLOW", "ERRO", "falhou", 300, 2),
        AutomationEventRow(3000, 2, "B", "SEND_DM", "SUCESSO", null, 700, 1),
    )
    val rep = AutomationReportBuilder.build(evRows, 0, 5000)
    check("relatorio total", rep.total == 3)
    check("relatorio sucessos", rep.success == 2)
    check("relatorio falhas", rep.failures == 1)
    check("relatorio taxa", rep.successRate == 66)
    check("relatorio por automacao", rep.byAutomation["A"] == 2)
    check("relatorio erros", rep.errors.size == 1)
    check("relatorio duracao", rep.totalDurationMs == 1500L)
    check("relatorio recuperacoes", rep.totalRecoveries == 3)
    check("relatorio texto contem titulo", AutomationReportBuilder.toText(rep, "Relatório", "24h").contains("Relatório"))

    println()
    println("$checks verificações, $failures falha(s)")
    if (failures > 0) kotlin.system.exitProcess(1)
}
