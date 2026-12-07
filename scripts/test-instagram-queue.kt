import run.velixir.igpublisher.data.ItemStatus
import run.velixir.igpublisher.data.PublishQuota
import run.velixir.igpublisher.data.QueueItem
import run.velixir.igpublisher.data.VideoItem
import run.velixir.igpublisher.data.summary
import run.velixir.igpublisher.publish.PublishQueue

/**
 * ── TESTE DA FILA DE PUBLICAÇÃO ──────────────────────────────────────────────
 *
 * Cobre exatamente as regras que o pedido exige e que são fáceis de quebrar:
 *
 *   1. publica NA ORDEM montada;
 *   2. uma falha NÃO interrompe a fila — o próximo continua;
 *   3. "tentar de novo" devolve SÓ os que falharam;
 *   4. um item PUBLICADO nunca volta para a fila (não reposta);
 *   5. o resumo conta certo em cada etapa.
 *
 * Kotlin puro: roda na JVM, sem Android, sem rede.
 */

private var pass = 0
private var fail = 0

private fun check(name: String, fn: () -> Unit) {
    try {
        fn()
        println("  OK    $name")
        pass++
    } catch (e: Throwable) {
        println("  FALHA $name — ${e.message}")
        fail++
    }
}

private fun assertEq(expected: Any?, actual: Any?, label: String = "") {
    if (expected != actual) {
        throw AssertionError("$label esperado=$expected obtido=$actual")
    }
}

private fun video(n: Int) = VideoItem(
    uri = "content://media/video/$n",
    displayName = "video$n.mp4",
    sizeBytes = 1_000_000L * n,
    durationMs = 15_000L,
)

fun main() {
    println("\n=== Fila de publicação do Instagram ===\n")

    // ── 1. Ordem ────────────────────────────────────────────────────────────
    check("monta a fila na ordem dada, tudo pendente") {
        val q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        assertEq(3, q.size, "tamanho")
        assertEq("video1.mp4", q[0].video.displayName, "primeiro")
        assertEq("video3.mp4", q[2].video.displayName, "último")
        q.forEach { assertEq(ItemStatus.PENDING, it.status, "status") }
    }

    check("nextPendingIndex devolve o primeiro pendente") {
        val q = PublishQueue.build(listOf(video(1), video(2)))
        assertEq(0, PublishQueue.nextPendingIndex(q))
    }

    // ── 2. Publicação sequencial ────────────────────────────────────────────
    check("publica o primeiro e o próximo passa a ser o segundo") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        q = PublishQueue.markUploading(q, 0)
        q = PublishQueue.markProcessing(q, 0)
        q = PublishQueue.markPublished(q, 0, "media-1")
        assertEq(ItemStatus.PUBLISHED, q[0].status)
        assertEq("media-1", q[0].mediaId)
        assertEq(1, PublishQueue.nextPendingIndex(q), "próximo")
    }

    // ── 3. Falha não interrompe ─────────────────────────────────────────────
    check("falha no item 0 NÃO impede o item 1 de ser o próximo") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        q = PublishQueue.markFailed(q, 0, "vídeo muito longo")
        assertEq(ItemStatus.FAILED, q[0].status)
        assertEq("vídeo muito longo", q[0].error)
        assertEq(1, PublishQueue.nextPendingIndex(q), "deve pular o que falhou")
    }

    check("a fila continua até o fim mesmo com falhas no meio") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        q = PublishQueue.markFailed(q, 0, "erro A")
        q = PublishQueue.markPublished(q, 1, "media-2")
        q = PublishQueue.markFailed(q, 2, "erro C")
        assertEq(-1, PublishQueue.nextPendingIndex(q), "nada mais pendente")
        val s = q.summary()
        assertEq(1, s.published, "publicados")
        assertEq(2, s.failed, "falharam")
        assertEq(true, s.finished, "terminou")
    }

    // ── 4. Retry só dos que falharam ────────────────────────────────────────
    check("retry devolve SÓ os que falharam para pendente") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        q = PublishQueue.markPublished(q, 0, "media-1")
        q = PublishQueue.markFailed(q, 1, "erro B")
        q = PublishQueue.markPublished(q, 2, "media-3")

        val retried = PublishQueue.retryFailed(q)
        assertEq(ItemStatus.PUBLISHED, retried[0].status, "publicado 0 continua publicado")
        assertEq(ItemStatus.PENDING, retried[1].status, "falhado 1 volta a pendente")
        assertEq(ItemStatus.PUBLISHED, retried[2].status, "publicado 2 continua publicado")
        assertEq(null, retried[1].error, "erro limpo")
    }

    check("retry NUNCA reposta um item já publicado") {
        var q = PublishQueue.build(listOf(video(1), video(2)))
        q = PublishQueue.markPublished(q, 0, "media-1")
        q = PublishQueue.markFailed(q, 1, "erro")
        val retried = PublishQueue.retryFailed(q)
        // O próximo a publicar deve ser o índice 1, nunca o 0.
        assertEq(1, PublishQueue.nextPendingIndex(retried), "não pode voltar ao 0")
        assertEq("media-1", retried[0].mediaId, "media_id preservado")
    }

    check("retry sem falhas não muda nada") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.markPublished(q, 0, "m")
        val retried = PublishQueue.retryFailed(q)
        assertEq(ItemStatus.PUBLISHED, retried[0].status)
        assertEq(false, PublishQueue.hasFailed(retried))
    }

    // ── 5. Progresso ────────────────────────────────────────────────────────
    check("progresso é limitado a 0..100") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.markProgress(q, 0, 150)
        assertEq(100, q[0].progress, "acima de 100")
        q = PublishQueue.markProgress(q, 0, -20)
        assertEq(0, q[0].progress, "abaixo de 0")
    }

    check("índice inválido não quebra a lista") {
        val q = PublishQueue.build(listOf(video(1)))
        val same = PublishQueue.markPublished(q, 99, "x")
        assertEq(1, same.size)
        assertEq(ItemStatus.PENDING, same[0].status)
    }

    // ── 6. Resumo ───────────────────────────────────────────────────────────
    check("resumo conta publicados, falhados e pendentes") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3), video(4)))
        q = PublishQueue.markPublished(q, 0, "m0")
        q = PublishQueue.markFailed(q, 1, "e1")
        q = PublishQueue.markUploading(q, 2)
        val s = q.summary()
        assertEq(4, s.total, "total")
        assertEq(1, s.published, "publicados")
        assertEq(1, s.failed, "falhados")
        assertEq(1, s.pending, "pendentes")
        assertEq(2, s.currentIndex, "índice atual")
        assertEq(2, s.done, "concluídos")
        assertEq(false, s.finished, "não terminou")
    }

    check("fila vazia: resumo zerado e terminado") {
        val s = emptyList<QueueItem>().summary()
        assertEq(0, s.total)
        assertEq(true, s.finished)
        assertEq(-1, s.currentIndex)
    }

    // ── 7. Estado de erro é limpo ao reenviar ───────────────────────────────
    check("marcar como enviando limpa o erro anterior") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.markFailed(q, 0, "erro antigo")
        q = PublishQueue.markUploading(q, 0)
        assertEq(null, q[0].error, "erro deve sumir")
        assertEq(ItemStatus.UPLOADING, q[0].status)
    }

    // ── 8. Legenda por item ──────────────────────────────────────────────────
    check("item sem legenda própria usa a legenda do lote") {
        val q = PublishQueue.build(listOf(video(1)))
        assertEq("legenda do lote", q[0].effectiveCaption("legenda do lote"))
    }

    check("legenda própria do item vence a do lote") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.setCaption(q, 0, "só deste Reel")
        assertEq("só deste Reel", q[0].effectiveCaption("legenda do lote"))
    }

    check("legenda vazia é uma escolha, não 'usar a do lote'") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.setCaption(q, 0, "")
        assertEq("", q[0].effectiveCaption("legenda do lote"))
    }

    check("voltar a legenda para null restaura a do lote") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.setCaption(q, 0, "própria")
        q = PublishQueue.setCaption(q, 0, null)
        assertEq("lote", q[0].effectiveCaption("lote"))
    }

    // ── 9. Permalink ─────────────────────────────────────────────────────────
    check("publicado guarda o permalink quando existe") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.markPublished(q, 0, "media-1", "https://instagram.com/reel/abc")
        assertEq("https://instagram.com/reel/abc", q[0].permalink)
        assertEq("media-1", q[0].mediaId)
    }

    check("publicado sem permalink continua publicado") {
        var q = PublishQueue.build(listOf(video(1)))
        q = PublishQueue.markPublished(q, 0, "media-1")
        assertEq(ItemStatus.PUBLISHED, q[0].status)
        assertEq(null, q[0].permalink)
    }

    // ── 10. Cota ─────────────────────────────────────────────────────────────
    check("cota: restante é total menos usado") {
        val q = PublishQuota(used = 3, total = 25)
        assertEq(22, q.remaining)
        assertEq(false, q.exhausted)
    }

    check("cota esgotada quando usado alcança o total") {
        val q = PublishQuota(used = 25, total = 25)
        assertEq(0, q.remaining)
        assertEq(true, q.exhausted)
    }

    check("cota nunca fica negativa") {
        val q = PublishQuota(used = 30, total = 25)
        assertEq(0, q.remaining)
    }

    check("publishableCount limita a fila pela cota") {
        val q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        assertEq(3, PublishQueue.publishableCount(q, null), "sem cota: todos")
        assertEq(2, PublishQueue.publishableCount(q, PublishQuota(23, 25)), "cota 2")
        assertEq(0, PublishQueue.publishableCount(q, PublishQuota(25, 25)), "cota 0")
    }

    println("\n${pass} passou, ${fail} falhou\n")
    if (fail > 0) kotlin.system.exitProcess(1)
}
