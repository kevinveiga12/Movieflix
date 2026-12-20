package run.velixir.shortsuploader.publish

import run.velixir.shortsuploader.data.ItemStatus
import run.velixir.shortsuploader.data.QueueItem
import run.velixir.shortsuploader.data.VideoItem

/**
 * Fila de publicacao — logica pura, testada na JVM.
 *
 * Regras:
 *  - publica na ordem montada;
 *  - uma falha nao interrompe a fila;
 *  - "tentar de novo" devolve so os que falharam;
 *  - um item PUBLICADO nunca volta para a fila (nao duplica).
 */
object PublishQueue {

    fun build(videos: List<VideoItem>): List<QueueItem> =
        videos.map { QueueItem(video = it, status = ItemStatus.PENDING) }

    fun nextPendingIndex(items: List<QueueItem>): Int =
        items.indexOfFirst { it.status == ItemStatus.PENDING }

    fun markUploading(items: List<QueueItem>, index: Int): List<QueueItem> =
        update(items, index) { it.copy(status = ItemStatus.UPLOADING, progress = 0, error = null) }

    fun markProgress(items: List<QueueItem>, index: Int, percent: Int): List<QueueItem> =
        update(items, index) {
            it.copy(status = ItemStatus.UPLOADING, progress = percent.coerceIn(0, 100))
        }

    fun markPublished(
        items: List<QueueItem>,
        index: Int,
        videoId: String,
    ): List<QueueItem> =
        update(items, index) {
            it.copy(
                status = ItemStatus.PUBLISHED,
                progress = 100,
                videoId = videoId,
                error = null,
            )
        }

    fun markFailed(items: List<QueueItem>, index: Int, reason: String): List<QueueItem> =
        update(items, index) {
            it.copy(status = ItemStatus.FAILED, progress = -1, error = reason.ifBlank { "Erro desconhecido" })
        }

    fun retryFailed(items: List<QueueItem>): List<QueueItem> =
        items.map {
            if (it.status == ItemStatus.FAILED) {
                it.copy(status = ItemStatus.PENDING, progress = -1, error = null)
            } else {
                it
            }
        }

    fun hasFailed(items: List<QueueItem>): Boolean =
        items.any { it.status == ItemStatus.FAILED }

    fun hasPending(items: List<QueueItem>): Boolean =
        items.any { it.status == ItemStatus.PENDING }

    /**
     * Aplica o titulo/descricao padrao e a opcao de #Shorts.
     *
     * O YouTube limita o titulo a 100 caracteres; cortamos com seguranca para
     * nao receber 400 da API.
     */
    fun effectiveTitle(defaultTitle: String, itemTitle: String?, addShorts: Boolean): String {
        var t = (itemTitle ?: defaultTitle).trim()
        if (addShorts && !t.contains("#shorts", ignoreCase = true)) {
            t = if (t.isEmpty()) "#Shorts" else "$t #Shorts"
        }
        return t.take(100)
    }

    fun effectiveDescription(defaultDescription: String, itemDescription: String?, addShorts: Boolean): String {
        var d = (itemDescription ?: defaultDescription).trim()
        if (addShorts && !d.contains("#shorts", ignoreCase = true)) {
            d = if (d.isEmpty()) "#Shorts" else "$d\n#Shorts"
        }
        return d.take(5000)
    }

    private inline fun update(
        items: List<QueueItem>,
        index: Int,
        transform: (QueueItem) -> QueueItem,
    ): List<QueueItem> {
        if (index !in items.indices) return items
        return items.toMutableList().also { it[index] = transform(it[index]) }
    }
}
