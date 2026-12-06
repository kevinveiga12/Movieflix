package run.velixir.igpublisher.data

/**
 * ── MODELOS DO PUBLICADOR ────────────────────────────────────────────────────
 *
 * Tudo aqui é Kotlin puro (sem Android, sem Compose) para poder ser testado na
 * JVM. A lógica de fila e de estado vive em `PublishQueue`, que é o coração do
 * app: ela decide o que publicar, em que ordem, o que falhou e o que repetir.
 */

/** Um vídeo escolhido da galeria. */
data class VideoItem(
    /** `content://` do MediaStore — o app lê os bytes por aqui, sem copiar. */
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
)

/**
 * Estado de um item na fila.
 *
 * A ordem dos valores importa para a UI: ela mostra o rótulo e a cor de cada um.
 */
enum class ItemStatus {
    /** Ainda não começou. */
    PENDING,

    /** Enviando os bytes para o Instagram. */
    UPLOADING,

    /** Instagram está processando o vídeo (status_code != FINISHED). */
    PROCESSING,

    /** Publicado — tem media_id. */
    PUBLISHED,

    /** Falhou. `error` diz o motivo; pode ser repetido. */
    FAILED,
}

/** Um item da fila com o estado atual. */
data class QueueItem(
    val video: VideoItem,
    val status: ItemStatus = ItemStatus.PENDING,
    /** 0..100 durante o upload; -1 quando não se aplica. */
    val progress: Int = -1,
    /** Mensagem de erro legível, quando `status == FAILED`. */
    val error: String? = null,
    /** ID da mídia publicada, quando `status == PUBLISHED`. */
    val mediaId: String? = null,
)

/**
 * Resumo da fila para a UI.
 *
 * Calculado a partir da lista — nunca guardado em paralelo, para não haver dois
 * números que possam divergir.
 */
data class QueueSummary(
    val total: Int,
    val published: Int,
    val failed: Int,
    val pending: Int,
    val currentIndex: Int,
) {
    val done: Int get() = published + failed
    val finished: Boolean get() = done >= total
}

fun List<QueueItem>.summary(): QueueSummary {
    var published = 0
    var failed = 0
    var pending = 0
    var current = -1
    forEachIndexed { i, item ->
        when (item.status) {
            ItemStatus.PUBLISHED -> published++
            ItemStatus.FAILED -> failed++
            ItemStatus.PENDING -> pending++
            ItemStatus.UPLOADING, ItemStatus.PROCESSING -> {
                if (current < 0) current = i
            }
        }
    }
    return QueueSummary(
        total = size,
        published = published,
        failed = failed,
        pending = pending,
        currentIndex = current,
    )
}

/** Sessão do Instagram salva no aparelho. */
data class IgSession(
    /** Token de acesso de longa duração. */
    val accessToken: String,
    /** ID da conta profissional do Instagram (ig-user-id). */
    val igUserId: String,
    /** Nome de usuário, só para exibir na tela. */
    val username: String,
    /**
     * Foto de perfil da conta, quando o Meta devolve.
     *
     * É só um endereço HTTPS — não é credencial. Fica na sessão porque a tela
     * precisa mostrá-la no cabeçalho; se vier nula, a tela desenha a inicial do
     * usuário em vez de um espaço vazio.
     */
    val profilePictureUrl: String? = null,
    /** Quando o token expira (epoch ms). 0 = desconhecido. */
    val expiresAtMs: Long = 0L,
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs > 0 && nowMs >= expiresAtMs
}
