import run.velixir.shortsuploader.data.ItemStatus
import run.velixir.shortsuploader.data.QueueItem
import run.velixir.shortsuploader.data.VideoItem
import run.velixir.shortsuploader.data.summary
import run.velixir.shortsuploader.publish.PublishQueue

private var pass = 0
private var fail = 0

private fun check(name: String, fn: () -> Unit) {
    try { fn(); println("  OK    $name"); pass++ }
    catch (e: Throwable) { println("  FALHA $name — ${e.message}"); fail++ }
}

private fun assertEq(expected: Any?, actual: Any?, label: String = "") {
    if (expected != actual) throw AssertionError("$label esperado=$expected obtido=$actual")
}

private fun video(n: Int) = VideoItem(
    uri = "content://media/video/$n",
    displayName = "video$n.mp4",
    sizeBytes = 1_000_000L * n,
    durationMs = 15_000L,
)

fun main() {
    println("\n=== Fila de publicacao do YouTube Shorts ===\n")

    check("monta a fila na ordem dada, tudo pendente") {
        val q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        assertEq(3, q.size, "tamanho")
        assertEq("video1.mp4", q[0].video.displayName, "primeiro")
        q.forEach { assertEq(ItemStatus.PENDING, it.status, "status") }
    }

    check("publica na ordem e nunca reposta um publicado") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        assertEq(0, PublishQueue.nextPendingIndex(q), "primeiro")
        q = PublishQueue.markUploading(q, 0)
        q = PublishQueue.markPublished(q, 0, "abc")
        assertEq(1, PublishQueue.nextPendingIndex(q), "segundo")
        q = PublishQueue.markPublished(q, 1, "def")
        assertEq(2, PublishQueue.nextPendingIndex(q), "terceiro")
        q = PublishQueue.markPublished(q, 2, "ghi")
        assertEq(-1, PublishQueue.nextPendingIndex(q), "fim")
        assertEq(3, q.summary().published, "publicados")
    }

    check("falha nao interrompe a fila e retry so repete os que falharam") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3)))
        q = PublishQueue.markPublished(q, 0, "a")
        q = PublishQueue.markFailed(q, 1, "quota")
        assertEq(2, PublishQueue.nextPendingIndex(q), "segue para o proximo")
        q = PublishQueue.markPublished(q, 2, "c")
        assertEq(true, PublishQueue.hasFailed(q), "tem falha")
        q = PublishQueue.retryFailed(q)
        assertEq(ItemStatus.PENDING, q[1].status, "falha volta a pendente")
        assertEq(ItemStatus.PUBLISHED, q[0].status, "publicado continua publicado")
        assertEq(ItemStatus.PUBLISHED, q[2].status, "publicado continua publicado")
        assertEq(1, PublishQueue.nextPendingIndex(q), "so o que falhou")
    }

    check("resumo conta certo") {
        var q = PublishQueue.build(listOf(video(1), video(2), video(3), video(4)))
        q = PublishQueue.markPublished(q, 0, "a")
        q = PublishQueue.markFailed(q, 1, "erro")
        q = PublishQueue.markUploading(q, 2)
        val s = q.summary()
        assertEq(4, s.total, "total")
        assertEq(1, s.published, "publicados")
        assertEq(1, s.failed, "falhas")
        assertEq(1, s.pending, "pendentes")
        assertEq(2, s.currentIndex, "atual")
    }

    check("titulo e descricao padrao com #Shorts e limite de 100 chars") {
        val t = PublishQueue.effectiveTitle("Meu titulo", null, true)
        assertEq("Meu titulo #Shorts", t, "titulo")
        val t2 = PublishQueue.effectiveTitle("Meu titulo #shorts", null, true)
        assertEq("Meu titulo #shorts", t2, "nao duplica hashtag")
        val long = PublishQueue.effectiveTitle("x".repeat(150), null, false)
        assertEq(100, long.length, "limite")
        val d = PublishQueue.effectiveDescription("Desc", null, true)
        assertEq("Desc\n#Shorts", d, "descricao")
    }

    println("\n$pass passaram, $fail falharam")
    if (fail > 0) kotlin.system.exitProcess(1)
}
