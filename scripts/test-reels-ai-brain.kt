import run.velixir.reelsai.brain.AiBrain
import run.velixir.reelsai.brain.BrainAction
import run.velixir.reelsai.brain.BrainContext
import run.velixir.reelsai.brain.NodeInfo
import run.velixir.reelsai.brain.ScreenBrain
import run.velixir.reelsai.brain.ScreenSnapshot
import run.velixir.reelsai.brain.Stage
import run.velixir.reelsai.data.ReelItem
import run.velixir.reelsai.data.ReelQueue
import run.velixir.reelsai.data.ReelStatus
import run.velixir.reelsai.data.stats

private var pass = 0
private var fail = 0

private fun check(name: String, fn: () -> Unit) {
    try { fn(); println("  OK    $name"); pass++ }
    catch (e: Throwable) { println("  FALHA $name — ${e.message}"); fail++ }
}

private fun assertEq(expected: Any?, actual: Any?, label: String = "") {
    if (expected != actual) throw AssertionError("$label esperado=$expected obtido=$actual")
}

private fun node(text: String, clickable: Boolean = true, x: Int = 100, y: Int = 200, editable: Boolean = false) =
    NodeInfo(text = text, clickable = clickable, editable = editable, left = x, top = y, right = x + 200, bottom = y + 80)

private fun snap(vararg nodes: NodeInfo, pkg: String = ScreenBrain.IG_PACKAGE) =
    ScreenSnapshot(packageName = pkg, nodes = nodes.toList())

fun main() {
    println("\n=== Cerebro e fila do Reels IA ===\n")

    check("classifica tela inicial do Instagram") {
        val s = snap(node("Criar"), node("Pesquisar"), node("Início"), node("Perfil"))
        assertEq(Stage.OPEN_CREATE, ScreenBrain.classify(s))
    }

    check("classifica seletor de midia") {
        val s = snap(node("Galeria"), node("Selecionar"), node("Recentes"))
        assertEq(Stage.PICK_MEDIA, ScreenBrain.classify(s))
    }

    check("classifica edicao com Avancar") {
        val s = snap(node("Cortar"), node("Capa"), node("Avançar"))
        assertEq(Stage.EDIT_NEXT, ScreenBrain.classify(s))
    }

    check("classifica legenda com campo editavel") {
        val s = snap(node("Legenda", editable = true), node("Avançar"))
        assertEq(Stage.CAPTION, ScreenBrain.classify(s))
    }

    check("tela de edicao com botao Legendas (ferramenta) nao vira tela de legenda") {
        val s = snap(node("Legendas"), node("Cortar"), node("Avançar"))
        assertEq(Stage.EDIT_NEXT, ScreenBrain.classify(s))
    }

    check("na edicao com ferramenta de legenda automatica so toca Avancar") {
        val s = snap(node("Legendas automáticas"), node("Cortar"), node("Avançar"))
        val a = ScreenBrain.decide(s, BrainContext())
        assert(a is BrainAction.TapNode && a.node.text == "Avançar") { "veio $a" }
    }

    check("nunca toca em ferramenta de legenda automatica/voz") {
        val s = snap(node("Legenda automática"), node("Voz"), node("Avançar"))
        val a = ScreenBrain.decide(s, BrainContext())
        assert(a is BrainAction.TapNode && a.node.text == "Avançar") { "veio $a" }
    }

    check("legenda vazia pausa e nao inventa legenda") {
        val s = snap(node("Legenda", editable = true), node("Avançar"))
        val a = ScreenBrain.decide(s, BrainContext(caption = "", captionTyped = false))
        assert(a is BrainAction.Pause) { "veio $a" }
    }

    check("sem campo editavel na tela de legenda pausa em vez de clicar") {
        val s = snap(node("Legenda"), node("Avançar"))
        val a = ScreenBrain.decide(s, BrainContext(caption = "x", captionTyped = false))
        assert(a is BrainAction.Pause) { "veio $a" }
    }

    check("classifica compartilhamento") {
        val s = snap(node("Legenda"), node("Capa"), node("Compartilhar"))
        assertEq(Stage.SHARE, ScreenBrain.classify(s))
    }

    check("classifica confirmacao de publicado") {
        val s = snap(node("Seu reel foi compartilhado"))
        assertEq(Stage.VERIFY, ScreenBrain.classify(s))
    }

    check("tela desconhecida pausa em vez de clicar") {
        val s = snap(node("Algo estranho"))
        val a = ScreenBrain.decide(s, BrainContext(attempts = 3))
        assert(a is BrainAction.Pause) { "esperava Pause, veio $a" }
    }

    check("verificacao de seguranca pausa e nunca contorna") {
        val s = snap(node("Confirme que é você"), node("Continuar"))
        val a = ScreenBrain.decide(s, BrainContext())
        assert(a is BrainAction.Pause) { "esperava Pause, veio $a" }
    }

    check("decide tocar no botao Criar pelo proprio no") {
        val s = snap(node("Criar", x = 900, y = 2200), node("Início"), node("Perfil"))
        val a = ScreenBrain.decide(s, BrainContext())
        assert(a is BrainAction.TapNode && a.node.text == "Criar") { "veio $a" }
    }

    check("decide digitar a legenda correta no campo") {
        val s = snap(node("Legenda", clickable = false), node("Avançar"))
        val a = ScreenBrain.decide(s, BrainContext(caption = "meu reel", captionTyped = false))
        assert(a is BrainAction.TypeText && a.text == "meu reel") { "veio $a" }
    }

    check("depois de digitar, avanca") {
        val s = snap(node("Legenda"), node("Avançar"))
        val a = ScreenBrain.decide(s, BrainContext(caption = "meu reel", captionTyped = true))
        assert(a is BrainAction.TapNode && a.node.text == "Avançar") { "veio $a" }
    }

    check("fila: publica na ordem e nunca reposta publicado") {
        var q = listOf(
            ReelItem("u1", "a.mp4"), ReelItem("u2", "b.mp4"), ReelItem("u3", "c.mp4"),
        )
        assertEq(0, ReelQueue.nextIndex(q))
        q = ReelQueue.markPublishing(q, 0)
        q = ReelQueue.markPublished(q, 0, 1000L)
        assertEq(1, ReelQueue.nextIndex(q))
        assertEq(1, q.stats().published)
        assertEq(2, q.stats().pending)
    }

    check("fila: erro nao interrompe e retry so dos erros") {
        var q = listOf(ReelItem("u1", "a.mp4"), ReelItem("u2", "b.mp4"))
        q = ReelQueue.markError(q, 0, "falhou")
        assertEq(1, ReelQueue.nextIndex(q))
        q = ReelQueue.markPublished(q, 1, 1000L)
        q = ReelQueue.retryErrors(q)
        assertEq(ReelStatus.QUEUED, q[0].status)
        assertEq(ReelStatus.PUBLISHED, q[1].status)
    }

    check("fila: reset nao reabre publicado") {
        var q = listOf(ReelItem("u1", "a.mp4"), ReelItem("u2", "b.mp4"))
        q = ReelQueue.markPublished(q, 0, 1000L)
        q = ReelQueue.markError(q, 1, "x")
        q = ReelQueue.resetQueue(q)
        assertEq(ReelStatus.PUBLISHED, q[0].status)
        assertEq(ReelStatus.QUEUED, q[1].status)
    }

    check("fila: legenda individual vence a padrao") {
        val item = ReelItem("u1", "a.mp4", caption = "minha")
        assertEq("minha", ReelQueue.captionFor(item, "padrao"))
        assertEq("padrao", ReelQueue.captionFor(ReelItem("u2", "b.mp4"), "padrao"))
    }

    check("retomada: progresso salvo e recuperado apos fechar") {
        var q = listOf(ReelItem("u1", "a.mp4"), ReelItem("u2", "b.mp4"))
        q = ReelQueue.markProgress(q, 0, ReelStatus.EDITING, "EDIT_NEXT", false, false, "avancar edicao")
        q = ReelQueue.recover(q)
        assertEq(ReelStatus.PAUSED, q[0].status)
        assertEq("EDIT_NEXT", q[0].stage)
        assertEq(0, ReelQueue.nextIndex(q))
    }

    check("retomada: nao repete legenda ja digitada") {
        val s = snap(node("Legenda"), node("Avançar"))
        val a = ScreenBrain.decide(s, BrainContext(caption = "x", captionTyped = true))
        assert(a is BrainAction.TapNode && a.node.text == "Avançar") { "veio $a" }
    }

    check("nao toca Compartilhar duas vezes") {
        val s = snap(node("Legenda"), node("Capa"), node("Compartilhar"))
        val a = ScreenBrain.decide(s, BrainContext(shareTapped = true))
        assert(a is BrainAction.Wait) { "veio $a" }
    }

    check("incerto nao e publicado e nao volta para fila") {
        var q = listOf(ReelItem("u1", "a.mp4"), ReelItem("u2", "b.mp4"))
        q = ReelQueue.markUncertain(q, 0, "nao confirmado")
        assertEq(ReelStatus.UNCERTAIN, q[0].status)
        assertEq(1, ReelQueue.nextIndex(q))
        assertEq(1, q.stats().errors)
        assertEq(0, q.stats().published)
    }

    check("classifica edicao so com Avancar") {
        val s = snap(node("Avançar"))
        assertEq(Stage.EDIT_NEXT, ScreenBrain.classify(s))
    }

    check("IA: monta prompt com objetivo, legenda e elementos") {
        val s = snap(node("Avan\u00e7ar", x = 900, y = 2200), node("Cortar"))
        val msg = AiBrain.buildMessages(s, BrainContext(caption = "meu reel"), Stage.EDIT_NEXT)
        assert(msg.contains("publicar um Reel")) { "sem objetivo" }
        assert(msg.contains("meu reel")) { "sem legenda" }
        assert(msg.contains("Avan\u00e7ar")) { "sem elementos" }
        assert(msg.contains("EDIT_NEXT")) { "sem etapa" }
    }

    check("IA: extrai content da resposta Chat Completions") {
        val resp = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"action\\\":\\\"tap\\\",\\\"i\\\":0,\\\"reason\\\":\\\"avancar\\\"}\"}}]}"
        val c = AiBrain.extractContent(resp)
        assert(c != null && c.contains("action")) { "content=$c" }
    }

    check("IA: decisao tap valida vira TapNode no elemento certo") {
        val s = snap(node("Avan\u00e7ar", x = 900, y = 2200), node("Cortar"))
        val resp = "{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"tap\\\",\\\"i\\\":0,\\\"reason\\\":\\\"avancar\\\"}\"}}]}"
        val a = AiBrain.parseDecision(resp, s, BrainContext())
        assert(a is BrainAction.TapNode && a.node.text == "Avan\u00e7ar") { "veio $a" }
    }

    check("IA: nunca aceita tocar em ferramenta proibida") {
        val s = snap(node("Legendas autom\u00e1ticas"), node("Avan\u00e7ar"))
        val resp = "{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"tap\\\",\\\"i\\\":0,\\\"reason\\\":\\\"x\\\"}\"}}]}"
        val a = AiBrain.parseDecision(resp, s, BrainContext())
        assert(a == null) { "deveria recusar, veio $a" }
    }

    check("IA: nunca aceita acao durante verificacao de seguranca") {
        val s = snap(node("Confirme que \u00e9 voc\u00ea"), node("Continuar"))
        val resp = "{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"tap\\\",\\\"i\\\":1,\\\"reason\\\":\\\"x\\\"}\"}}]}"
        val a = AiBrain.parseDecision(resp, s, BrainContext())
        assert(a == null) { "deveria recusar, veio $a" }
    }

    check("IA: type usa a legenda salva, nunca texto inventado") {
        val s = snap(node("Legenda", editable = true), node("Avan\u00e7ar"))
        val resp = "{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"type\\\",\\\"i\\\":0,\\\"text\\\":\\\"inventado\\\",\\\"reason\\\":\\\"legenda\\\"}\"}}]}"
        val a = AiBrain.parseDecision(resp, s, BrainContext(caption = "minha legenda"))
        assert(a is BrainAction.TypeText && a.text == "minha legenda") { "veio $a" }
    }

    check("IA: resposta invalida retorna null (fallback local)") {
        val s = snap(node("Avan\u00e7ar"))
        assert(AiBrain.parseDecision("nao e json", s, BrainContext()) == null)
        assert(AiBrain.parseDecision("{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"hack\\\"}\"}}]}", s, BrainContext()) == null)
    }

    check("IA: pause e done sao respeitados") {
        val s = snap(node("Avan\u00e7ar"))
        val p = AiBrain.parseDecision("{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"pause\\\",\\\"reason\\\":\\\"tela estranha\\\"}\"}}]}", s, BrainContext())
        assert(p is BrainAction.Pause) { "veio $p" }
        val d = AiBrain.parseDecision("{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"done\\\",\\\"reason\\\":\\\"ok\\\"}\"}}]}", s, BrainContext())
        assert(d is BrainAction.Done) { "veio $d" }
    }

    check("IA: prompt com visao inclui image_url base64") {
        val s = snap(node("Avan\u00e7ar"))
        val msg = AiBrain.buildMessages(s, BrainContext(caption = "x"), Stage.EDIT_NEXT, "QUJD", listOf("EDIT_NEXT:TapNode"))
        assert(msg.contains("image_url")) { "sem image_url" }
        assert(msg.contains("data:image/jpeg;base64,QUJD")) { "sem base64" }
        assert(msg.contains("HISTORICO_RECENTE")) { "sem historico" }
    }

    check("IA: prompt sem visao continua string simples") {
        val s = snap(node("Avan\u00e7ar"))
        val msg = AiBrain.buildMessages(s, BrainContext(caption = "x"), Stage.EDIT_NEXT)
        assert(!msg.contains("image_url")) { "nao deveria ter imagem" }
    }

    check("fluxo real: outro app vira OPEN_IG e decide abrir Instagram") {
        val s = snap(node("WhatsApp"), pkg = "com.whatsapp")
        assertEq(Stage.OPEN_IG, ScreenBrain.classify(s))
        val a = ScreenBrain.decide(s, BrainContext())
        assert(a is BrainAction.OpenApp && a.packageName == ScreenBrain.IG_PACKAGE) { "veio $a" }
    }

    check("fluxo real: menu de criacao escolhe Reel") {
        val s = snap(node("Reel"), node("Post"), node("Story"), node("Ao vivo"))
        assertEq(Stage.REEL_OPTION, ScreenBrain.classify(s))
        val a = ScreenBrain.decide(s, BrainContext())
        assert(a is BrainAction.TapNode && a.node.text == "Reel") { "veio $a" }
    }

    check("fluxo real: galeria seleciona o video da fila pelo nome") {
        val s = snap(node("Galeria"), node("reel_05.mp4"), node("reel_06.mp4"))
        val a = ScreenBrain.decide(s, BrainContext(videoName = "reel_05.mp4"))
        assert(a is BrainAction.TapNode && a.node.text == "reel_05.mp4") { "veio $a" }
    }

    check("IA: aceita back e open_app e inclui fluxo real no prompt") {
        val s = snap(node("Perfil"), node("Compartilhar perfil"))
        val b = AiBrain.parseDecision("{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"back\\\",\\\"reason\\\":\\\"voltar\\\"}\"}}]}", s, BrainContext())
        assert(b is BrainAction.Back) { "veio $b" }
        val o = AiBrain.parseDecision("{\"choices\":[{\"message\":{\"content\":\"{\\\"action\\\":\\\"open_app\\\",\\\"reason\\\":\\\"abrir\\\"}\"}}]}", s, BrainContext())
        assert(o is BrainAction.OpenApp) { "veio $o" }
        val msg = AiBrain.buildMessages(s, BrainContext(caption = "x", videoName = "reel_05.mp4", queuePosition = 5, queueTotal = 10), Stage.OPEN_CREATE)
        assert(msg.contains("FLUXO_REAL")) { "sem fluxo" }
        assert(msg.contains("reel_05.mp4")) { "sem video" }
        assert(msg.contains("5/10")) { "sem posicao" }
    }

    check("fluxo detalhado: bottom sheet Criar com todas as opcoes vira REEL_OPTION e toca Reel") {
        val s = snap(
            node("Reel"), node("Edits"), node("Post"), node("Story"), node("Destaques"),
            node("S\u00e9rie"), node("Live"), node("An\u00fancio"), node("Canal"),
        )
        assertEq(Stage.REEL_OPTION, ScreenBrain.classify(s))
        val a = ScreenBrain.decide(s, BrainContext())
        assert(a is BrainAction.TapNode && a.node.text == "Reel") { "veio $a" }
    }

    check("fluxo detalhado: seletor Novo reel com abas vira PICK_MEDIA e nao toca Rascunhos/Modelos") {
        val s = snap(
            node("Novo reel"), node("Edits"), node("Rascunhos"), node("Modelos"),
            node("Recentes"), node("reel_05.mp4"), node("0:59"),
        )
        assertEq(Stage.PICK_MEDIA, ScreenBrain.classify(s))
        val a = ScreenBrain.decide(s, BrainContext(videoName = "reel_05.mp4"))
        assert(a is BrainAction.TapNode && a.node.text == "reel_05.mp4") { "veio $a" }
    }

    check("fluxo detalhado: seletor sem o video rola Recentes (Swipe)") {
        val s = snap(node("Novo reel"), node("Recentes"), node("outro.mp4"))
        val a = ScreenBrain.decide(s, BrainContext(videoName = "reel_05.mp4", attempts = 1))
        assert(a is BrainAction.Swipe) { "veio $a" }
    }

    check("fluxo detalhado: tela final Novo reel com legenda e Compartilhar vira SHARE") {
        val s = snap(
            node("Novo reel"), node("Editar capa"), node("Escreva uma legenda e adicione hashtags...", editable = true),
            node("Hashtags"), node("Enquete"), node("Comando"), node("Salvar rascunho"), node("Compartilhar"),
        )
        assertEq(Stage.SHARE, ScreenBrain.classify(s))
        val a = ScreenBrain.decide(s, BrainContext(caption = "minha legenda", captionTyped = false))
        assert(a is BrainAction.TypeText && a.text == "minha legenda") { "veio $a" }
        val b = ScreenBrain.decide(s, BrainContext(caption = "minha legenda", captionTyped = true))
        assert(b is BrainAction.TapNode && b.node.text == "Compartilhar") { "veio $b" }
    }

    check("fluxo detalhado: nunca toca Salvar rascunho nem Compartilhar perfil") {
        val s = snap(node("Salvar rascunho"), node("Compartilhar perfil"), node("Compartilhar"))
        val a = ScreenBrain.decide(s, BrainContext(caption = "x", captionTyped = true))
        assert(a is BrainAction.TapNode && a.node.text == "Compartilhar") { "veio $a" }
    }

    check("fluxo detalhado: tela de envio vira UPLOAD e espera sem clicar") {
        val s = snap(node("Compartilhando..."), node("Enviando"))
        assertEq(Stage.UPLOAD, ScreenBrain.classify(s))
        val a = ScreenBrain.decide(s, BrainContext(shareTapped = true))
        assert(a is BrainAction.Wait) { "veio $a" }
    }

    check("fluxo detalhado: apos Compartilhar, voltar ao perfil confirma Done") {
        val s = snap(node("Criar"), node("Pesquisar"), node("In\u00edcio"), node("Perfil"))
        val a = ScreenBrain.decide(s, BrainContext(shareTapped = true))
        assert(a is BrainAction.Done) { "veio $a" }
    }

    check("fluxo detalhado: prompt do ChatGPT descreve bottom sheet Criar e tela final") {
        val s = snap(node("Reel"), node("Post"))
        val msg = AiBrain.buildMessages(s, BrainContext(caption = "x"), Stage.REEL_OPTION)
        assert(msg.contains("Bottom sheet 'Criar'")) { "sem bottom sheet" }
        assert(msg.contains("Novo reel")) { "sem seletor" }
        assert(msg.contains("Escreva uma legenda e adicione hashtags")) { "sem tela final" }
        assert(msg.contains("Salvar rascunho")) { "sem aviso rascunho" }
    }

    println("\nResultado: $pass ok, $fail falhas")
    if (fail > 0) kotlin.system.exitProcess(1)
}