import run.velixir.socialbotpro.v3.*

private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (cond) println("  OK   $name")
    else { failures++; println("  FAIL $name ${if (detail.isNotEmpty()) "— $detail" else ""}") }
}

fun main() {
    println("== SessionStateMachine ==")
    val now = 1_000_000L
    check("sem url = CARREGANDO",
        SessionStateMachine.evaluate(null, false, emptyList(), null, null, null, now).state == SessionState.CARREGANDO)
    check("login sem cookie = LOGIN_NECESSARIO",
        SessionStateMachine.evaluate("https://www.instagram.com/accounts/login/", false, listOf("Entrar"), null, null, null, now).state == SessionState.LOGIN_NECESSARIO)
    check("login com cookie = SESSAO_EXPIRADA",
        SessionStateMachine.evaluate("https://www.instagram.com/accounts/login/", true, listOf("Entrar"), null, null, null, now).state == SessionState.SESSAO_EXPIRADA)
    check("desafio = VERIFICACAO_NECESSARIA",
        SessionStateMachine.evaluate("https://www.instagram.com/", true, listOf("Confirme que é você"), "x", null, null, now).state == SessionState.VERIFICACAO_NECESSARIA)
    check("cookie + perfil = CONECTADO",
        SessionStateMachine.evaluate("https://www.instagram.com/", true, listOf("Início"), "movieflixplaybr", "Movieflix Play BR", null, now).state == SessionState.CONECTADO)
    check("cookie sem perfil = PERFIL_NAO_IDENTIFICADO",
        SessionStateMachine.evaluate("https://www.instagram.com/", true, listOf("Início"), null, null, null, now).state == SessionState.PERFIL_NAO_IDENTIFICADO)
    check("sem cookie = NAO_CONECTADO",
        SessionStateMachine.evaluate("https://www.instagram.com/", false, listOf("Início"), null, null, null, now).state == SessionState.NAO_CONECTADO)
    check("erro de carga = ERRO",
        SessionStateMachine.evaluate("https://www.instagram.com/", true, emptyList(), "x", null, null, now, "Falha").state == SessionState.ERRO)

    println("== V3QueuePlanner ==")
    val tasks = listOf(
        V3Task(id = 1, automationId = 1, position = 1, title = "A", status = V3TaskStatus.CONCLUIDA),
        V3Task(id = 2, automationId = 1, position = 2, title = "B", status = V3TaskStatus.PENDENTE),
        V3Task(id = 3, automationId = 1, position = 3, title = "C", status = V3TaskStatus.FALHA),
        V3Task(id = 4, automationId = 1, position = 4, title = "D", status = V3TaskStatus.PENDENTE),
    )
    check("próxima é B", V3QueuePlanner.nextTask(tasks, "lista")?.id == 2L)
    val p = V3QueuePlanner.progress(tasks, V3AutomationState.PARADA)
    check("progresso total 4", p.total == 4)
    check("progresso done 1", p.done == 1)
    check("progresso failed 1", p.failed == 1)
    check("progresso pending 2", p.pending == 2)
    check("percent 50", p.percent == 50)
    check("ordem aleatória determinística",
        V3QueuePlanner.order(tasks, "aleatoria", 7).map { it.id } == V3QueuePlanner.order(tasks, "aleatoria", 7).map { it.id })
    check("ordem aleatória preserva itens",
        V3QueuePlanner.order(tasks, "aleatoria", 7).map { it.id }.toSet() == tasks.map { it.id }.toSet())

    println("== Janela de horário ==")
    val s = V3AutomationSettings(startTime = "08:00", endTime = "22:00", daysOfWeek = "1,2,3,4,5")
    check("dentro da janela", V3QueuePlanner.withinWindow(s, 10, 0, 3))
    check("antes do início", !V3QueuePlanner.withinWindow(s, 7, 59, 3))
    check("depois do fim", !V3QueuePlanner.withinWindow(s, 22, 1, 3))
    check("dia fora", !V3QueuePlanner.withinWindow(s, 10, 0, 6))
    check("janela vazia = sempre", V3QueuePlanner.withinWindow(V3AutomationSettings(), 3, 0, 7))

    println("== MediaQueuePlanner ==")
    val media = listOf(
        MediaQueueItem(id = 1, uri = "a", position = 1, state = MediaState.PUBLICADA_CONFIRMADA),
        MediaQueueItem(id = 2, uri = "b", position = 2, state = MediaState.PRONTA),
        MediaQueueItem(id = 3, uri = "c", position = 3, state = MediaState.AGUARDANDO),
    )
    check("próxima mídia é 2", MediaQueuePlanner.next(media)?.id == 2L)
    val re = MediaQueuePlanner.reorder(media, 0, 2)
    check("reordenação move item", re.map { it.id } == listOf(2L, 3L, 1L))
    check("reordenação renumera", re.map { it.position } == listOf(1, 2, 3))
    check("valida imagem", MediaQueuePlanner.validate("image/jpeg", 1000) == null)
    check("valida vídeo", MediaQueuePlanner.validate("video/mp4", 1000) == null)
    check("rejeita texto", MediaQueuePlanner.validate("text/plain", 1000) != null)
    check("rejeita vazio", MediaQueuePlanner.validate("image/png", 0) != null)
    check("contagem por estado", MediaQueuePlanner.counts(media)[MediaState.PRONTA] == 1)

    println("== V3ReportBuilder ==")
    val rows = listOf(
        V3EventRow(100, 1, "Aut A", "TAREFA", "SUCESSO", null, 10),
        V3EventRow(200, 1, "Aut A", "TAREFA", "ERRO", "falha", 20),
        V3EventRow(300, 2, "Aut B", "TAREFA", "PUBLICADA_CONFIRMADA", null, 30),
        V3EventRow(400, 2, "Aut B", "TAREFA", "RESULTADO_NAO_CONFIRMADO", null, 40),
        V3EventRow(500, 2, "Aut B", "TAREFA", "CANCELADO", null, 50),
    )
    val r = V3ReportBuilder.build(rows, 0, 1000)
    check("relatório total 5", r.total == 5)
    check("relatório sucesso 1", r.success == 1)
    check("relatório falha 1", r.failures == 1)
    check("relatório cancelada 1", r.cancelled == 1)
    check("relatório publicada confirmada 1", r.confirmedPublications == 1)
    check("relatório não confirmado 1", r.unconfirmedResults == 1)
    check("relatório por automação", r.byAutomation["Aut A"] == 2 && r.byAutomation["Aut B"] == 3)
    check("relatório filtra período", V3ReportBuilder.build(rows, 0, 250).total == 2)
    check("texto contém título", V3ReportBuilder.toText(r, "Teste", "Hoje").contains("MovieFlix Social Bot PRO"))

    println()
    println("$checks verificações, $failures falha(s)")
    if (failures > 0) kotlin.system.exitProcess(1)
}
