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

    println()
    println("$checks verificações, $failures falha(s)")
    if (failures > 0) kotlin.system.exitProcess(1)
}
