package run.velixir.reelsai.data

/**
 * Modelos e regra de fila do Reels IA — Kotlin puro (sem Android),
 * para a logica ser testada na JVM.
 */

enum class ReelStatus {
    QUEUED,            // Na fila
    PREPARING,         // Preparando (abrindo o Instagram)
    SELECTED,          // Video selecionado no Instagram
    EDITING,           // Na tela de edicao
    CAPTION_INSERTED,  // Legenda inserida
    READY_TO_PUBLISH,  // Pronto para publicar
    PUBLISHING,        // Publicando
    PUBLISHED,         // Publicado
    PAUSED,            // Pausado
    ERROR,             // Erro
    SKIPPED,           // Ignorado
    UNCERTAIN,         // Publicacao incerta (nao confirmada, nao repetir)
}

data class ReelItem(
    val uri: String,
    val name: String,
    val caption: String = "",
    val status: ReelStatus = ReelStatus.QUEUED,
    val error: String? = null,
    val publishedAtMs: Long = 0L,
    /** Ultima etapa concluida (nome do Stage do cerebro). */
    val stage: String = "",
    /** Legenda ja digitada no campo do Instagram. */
    val captionTyped: Boolean = false,
    /** Botao Compartilhar ja foi tocado (evita publicar duas vezes). */
    val shareTapped: Boolean = false,
    /** Tentativas de publicacao. */
    val attempts: Int = 0,
    /** Ultima acao executada (diagnostico). */
    val lastAction: String = "",
)

data class ReelSettings(
    /** Intervalo entre publicacoes, em segundos. */
    val intervalSeconds: Int = 45,
    /** Velocidade da automacao: 0 = cautelosa, 1 = normal, 2 = rapida. */
    val speed: Int = 1,
    /** Modo de reconhecimento: "visual" (texto + acessibilidade) ou "estrito". */
    val recognitionMode: String = "visual",
    /** Pausa automatica diante de tela desconhecida / verificacao de seguranca. */
    val pauseOnUnknown: Boolean = true,
    /** Notificacoes de progresso. */
    val notifications: Boolean = true,
    /** Legenda padrao aplicada a videos sem legenda. */
    val defaultCaption: String = "",
    /** Cerebro de IA (LLM) habilitado. Sem chave/endpoint usa o cerebro local. */
    val aiEnabled: Boolean = true,
    /** Endpoint compativel com OpenAI Chat Completions. */
    val aiEndpoint: String = "https://api.openai.com/v1/chat/completions",
    /** Modelo de visao/linguagem. */
    val aiModel: String = "gpt-4o-mini",
    /** Chave da API (fica apenas no aparelho, nunca vai para o repositorio). */
    val aiApiKey: String = "",
    /** Enviar captura de tela (visao) junto com a arvore de acessibilidade. */
    val aiVision: Boolean = true,
)

data class QueueStats(
    val total: Int,
    val published: Int,
    val pending: Int,
    val errors: Int,
    val skipped: Int,
    val currentIndex: Int,
) {
    val done: Int get() = published + errors + skipped
    val finished: Boolean get() = total > 0 && done >= total
}

fun List<ReelItem>.stats(): QueueStats {
    var published = 0
    var pending = 0
    var errors = 0
    var skipped = 0
    var current = -1
    forEachIndexed { i, item ->
        when (item.status) {
            ReelStatus.PUBLISHED -> published++
            ReelStatus.ERROR, ReelStatus.UNCERTAIN -> errors++
            ReelStatus.SKIPPED -> skipped++
            ReelStatus.PUBLISHING -> {
                pending++
                if (current < 0) current = i
            }
            else -> pending++
        }
    }
    return QueueStats(size, published, pending, errors, skipped, current)
}

/** Regras puras da fila. */
object ReelQueue {

    fun nextIndex(items: List<ReelItem>): Int =
        items.indexOfFirst { it.status == ReelStatus.QUEUED || it.status == ReelStatus.PAUSED }

    fun markPublishing(items: List<ReelItem>, index: Int): List<ReelItem> =
        update(items, index) { it.copy(status = ReelStatus.PUBLISHING, error = null) }

    fun markPublished(items: List<ReelItem>, index: Int, nowMs: Long): List<ReelItem> =
        update(items, index) {
            it.copy(
                status = ReelStatus.PUBLISHED, error = null, publishedAtMs = nowMs,
                shareTapped = false, captionTyped = false, stage = "",
            )
        }

    fun markError(items: List<ReelItem>, index: Int, reason: String): List<ReelItem> =
        update(items, index) {
            it.copy(
                status = ReelStatus.ERROR,
                error = reason.ifBlank { "Erro desconhecido" },
                attempts = it.attempts + 1,
            )
        }

    fun markUncertain(items: List<ReelItem>, index: Int, reason: String): List<ReelItem> =
        update(items, index) {
            it.copy(
                status = ReelStatus.UNCERTAIN,
                error = reason.ifBlank { "Publicacao nao confirmada" },
                attempts = it.attempts + 1,
            )
        }

    fun markSkipped(items: List<ReelItem>, index: Int): List<ReelItem> =
        update(items, index) { it.copy(status = ReelStatus.SKIPPED, error = null) }

    /** Salva o progresso da etapa atual do item (para retomada). */
    fun markProgress(
        items: List<ReelItem>,
        index: Int,
        status: ReelStatus,
        stage: String,
        captionTyped: Boolean,
        shareTapped: Boolean,
        lastAction: String,
    ): List<ReelItem> = update(items, index) {
        it.copy(
            status = status,
            stage = stage,
            captionTyped = captionTyped,
            shareTapped = shareTapped,
            lastAction = lastAction,
        )
    }

    fun pauseAll(items: List<ReelItem>): List<ReelItem> =
        items.map {
            if (it.status == ReelStatus.PUBLISHING || it.status == ReelStatus.PREPARING ||
                it.status == ReelStatus.SELECTED || it.status == ReelStatus.EDITING ||
                it.status == ReelStatus.CAPTION_INSERTED || it.status == ReelStatus.READY_TO_PUBLISH
            ) it.copy(status = ReelStatus.PAUSED) else it
        }

    fun resumePaused(items: List<ReelItem>): List<ReelItem> =
        items.map {
            if (it.status == ReelStatus.PAUSED) it.copy(status = ReelStatus.QUEUED) else it
        }

    /** Recupera itens que ficaram "em andamento" quando o app fechou. */
    fun recover(items: List<ReelItem>): List<ReelItem> =
        items.map {
            if (it.status == ReelStatus.PUBLISHING || it.status == ReelStatus.PREPARING ||
                it.status == ReelStatus.SELECTED || it.status == ReelStatus.EDITING ||
                it.status == ReelStatus.CAPTION_INSERTED || it.status == ReelStatus.READY_TO_PUBLISH
            ) it.copy(status = ReelStatus.PAUSED) else it
        }

    /** Devolve para a fila somente os itens com erro (nunca os ja publicados). */
    fun retryErrors(items: List<ReelItem>): List<ReelItem> =
        items.map {
            if (it.status == ReelStatus.ERROR) it.copy(status = ReelStatus.QUEUED, error = null) else it
        }

    /** Reinicia a fila inteira, exceto os ja publicados (evita duplicar). */
    fun resetQueue(items: List<ReelItem>): List<ReelItem> =
        items.map {
            if (it.status == ReelStatus.PUBLISHED) it
            else it.copy(
                status = ReelStatus.QUEUED, error = null, stage = "",
                captionTyped = false, shareTapped = false,
            )
        }

    fun captionFor(item: ReelItem, defaultCaption: String): String =
        item.caption.ifBlank { defaultCaption }.trim()

    private fun update(items: List<ReelItem>, index: Int, f: (ReelItem) -> ReelItem): List<ReelItem> {
        if (index !in items.indices) return items
        return items.mapIndexed { i, item -> if (i == index) f(item) else item }
    }
}
