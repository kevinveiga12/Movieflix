package run.velixir.igpublisher.publish

import run.velixir.igpublisher.data.ItemStatus
import run.velixir.igpublisher.data.PublishQuota
import run.velixir.igpublisher.data.QueueItem
import run.velixir.igpublisher.data.VideoItem

/**
 * ── FILA DE PUBLICAÇÃO — LÓGICA PURA ─────────────────────────────────────────
 *
 * Este arquivo NÃO conhece Android, rede nem Compose. Ele só decide:
 *
 *   • qual é o próximo item a publicar;
 *   • o que acontece quando um item é publicado ou falha;
 *   • o que "repetir os que falharam" significa.
 *
 * Por que separar: a regra que o pedido exige — "se um vídeo falhar, registrar
 * o motivo, continuar a fila com o próximo e permitir tentar de novo os que
 * falharam, SEM repetir os que já foram publicados" — é fácil de escrever e
 * fácil de quebrar. Aqui ela é uma função pura, coberta por teste na JVM
 * (`scripts/test-instagram-queue.mjs` compila este arquivo com kotlinc).
 *
 * ── A REGRA DE ORDEM ─────────────────────────────────────────────────────────
 *
 * A fila é publicada NA ORDEM EM QUE FOI MONTADA. `nextPendingIndex` devolve o
 * primeiro item `PENDING` — nunca um `PUBLISHED` (não reposta) e nunca um
 * `FAILED` (só volta se o usuário pedir retry). Isso é o que garante que
 * "continuar a fila" não vire "recomeçar a fila".
 */
object PublishQueue {

    /** Monta a fila a partir dos vídeos escolhidos, todos pendentes. */
    fun build(videos: List<VideoItem>): List<QueueItem> =
        videos.map { QueueItem(video = it, status = ItemStatus.PENDING) }

    /**
     * Índice do próximo item a publicar, ou -1 se não há mais nada pendente.
     *
     * Ignora `PUBLISHED` (já foi) e `FAILED` (só com retry explícito).
     */
    fun nextPendingIndex(items: List<QueueItem>): Int =
        items.indexOfFirst { it.status == ItemStatus.PENDING }

    /** Marca um item como enviando. */
    fun markUploading(items: List<QueueItem>, index: Int): List<QueueItem> =
        update(items, index) { it.copy(status = ItemStatus.UPLOADING, progress = 0, error = null) }

    /** Atualiza o progresso do upload (0..100). */
    fun markProgress(items: List<QueueItem>, index: Int, percent: Int): List<QueueItem> =
        update(items, index) {
            it.copy(status = ItemStatus.UPLOADING, progress = percent.coerceIn(0, 100))
        }

    /** O upload terminou; o Instagram está processando. */
    fun markProcessing(items: List<QueueItem>, index: Int): List<QueueItem> =
        update(items, index) { it.copy(status = ItemStatus.PROCESSING, progress = 100) }

    /** Publicado com sucesso. */
    fun markPublished(
        items: List<QueueItem>,
        index: Int,
        mediaId: String,
        permalink: String? = null,
    ): List<QueueItem> =
        update(items, index) {
            it.copy(
                status = ItemStatus.PUBLISHED,
                progress = 100,
                mediaId = mediaId,
                permalink = permalink,
                error = null,
            )
        }

    /**
     * Define a legenda de um item.
     *
     * `null` volta a usar a legenda do lote. Uma string (mesmo vazia) é uma
     * legenda própria — vazio é uma escolha legítima (post sem texto).
     */
    fun setCaption(items: List<QueueItem>, index: Int, caption: String?): List<QueueItem> =
        update(items, index) { it.copy(caption = caption) }

    /**
     * Quantos itens ainda podem ser publicados com a cota informada.
     *
     * Serve para avisar ANTES de começar: se a conta só tem 3 posts livres e a
     * fila tem 20, é melhor dizer isso agora do que falhar no item 4.
     */
    fun publishableCount(items: List<QueueItem>, quota: PublishQuota?): Int {
        val pending = items.count { it.status == ItemStatus.PENDING }
        if (quota == null) return pending
        return minOf(pending, quota.remaining)
    }

    /**
     * Falhou. O item fica `FAILED` com o motivo — e a fila SEGUE, porque
     * `nextPendingIndex` simplesmente pula para o próximo `PENDING`.
     */
    fun markFailed(items: List<QueueItem>, index: Int, reason: String): List<QueueItem> =
        update(items, index) {
            it.copy(status = ItemStatus.FAILED, progress = -1, error = reason.ifBlank { "Erro desconhecido" })
        }

    /**
     * Devolve os itens que falharam para `PENDING`, para serem tentados de novo.
     *
     * NÃO toca nos `PUBLISHED`: repetir um post já publicado duplicaria o
     * conteúdo na conta. É exatamente a garantia que o pedido exige.
     */
    fun retryFailed(items: List<QueueItem>): List<QueueItem> =
        items.map {
            if (it.status == ItemStatus.FAILED) {
                it.copy(status = ItemStatus.PENDING, progress = -1, error = null)
            } else {
                it
            }
        }

    /** Há algo para repetir? */
    fun hasFailed(items: List<QueueItem>): Boolean =
        items.any { it.status == ItemStatus.FAILED }

    /** Há algo pendente? */
    fun hasPending(items: List<QueueItem>): Boolean =
        items.any { it.status == ItemStatus.PENDING }

    private inline fun update(
        items: List<QueueItem>,
        index: Int,
        transform: (QueueItem) -> QueueItem,
    ): List<QueueItem> {
        if (index !in items.indices) return items
        return items.toMutableList().also { it[index] = transform(it[index]) }
    }
}
