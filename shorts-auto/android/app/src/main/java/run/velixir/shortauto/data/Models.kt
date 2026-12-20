package run.velixir.shortauto.data

/**
 * Modelos do MovieFlix Shorts Auto.
 *
 * Tudo aqui e Kotlin puro (sem Android, sem Compose) para poder ser testado na
 * JVM. A regra da fila vive em `PublishQueue`.
 */

/** Um video escolhido da galeria. */
data class VideoItem(
    /** `content://` do MediaStore — o app le os bytes por aqui, sem copiar. */
    val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
)

enum class ItemStatus {
    PENDING,
    UPLOADING,
    PUBLISHED,
    FAILED,
}

/** Um item da fila com o estado atual. */
data class QueueItem(
    val video: VideoItem,
    val status: ItemStatus = ItemStatus.PENDING,
    /** 0..100 durante o upload; -1 quando nao se aplica. */
    val progress: Int = -1,
    /** Mensagem de erro legivel, quando `status == FAILED`. */
    val error: String? = null,
    /** ID do video no YouTube, quando `status == PUBLISHED`. */
    val videoId: String? = null,
    /** Titulo usado neste item (null = usar o titulo padrao). */
    val title: String? = null,
    /** Descricao usada neste item (null = usar a descricao padrao). */
    val description: String? = null,
) {
    fun effectiveTitle(defaultTitle: String): String = title ?: defaultTitle
    fun effectiveDescription(defaultDescription: String): String = description ?: defaultDescription
}

/** Resumo da fila para a UI. */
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
            ItemStatus.UPLOADING -> if (current < 0) current = i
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

/** Sessao do Google salva no aparelho (cifrada). */
data class GoogleSession(
    val accessToken: String,
    val refreshToken: String?,
    /** Quando o access token expira (epoch ms). */
    val expiresAtMs: Long,
    /** ID do canal do YouTube conectado. */
    val channelId: String,
    val channelTitle: String,
    val channelThumbnailUrl: String? = null,
    /** E-mail da conta Google, quando o id_token trouxe. */
    val email: String? = null,
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs > 0 && nowMs >= expiresAtMs - 60_000L
}

/** Configuracoes de publicacao, persistidas no aparelho. */
data class PublishSettings(
    val defaultTitle: String = DEFAULT_TITLE,
    val defaultDescription: String = DEFAULT_DESCRIPTION,
    /** public | unlisted | private */
    val privacy: String = "public",
    /** Intervalo entre publicacoes, em segundos. */
    val intervalSeconds: Int = 60,
    /** Categoria do YouTube (22 = People & Blogs). */
    val categoryId: String = "22",
    /** Adiciona #Shorts ao titulo/descricao se ainda nao houver. */
    val addShortsHashtag: Boolean = true,
    /** Inicia a publicacao automaticamente ao montar a fila. */
    val autoStart: Boolean = false,
    /** Limite de itens por fila (0 = sem limite). */
    val maxPerQueue: Int = 0,
    /** Client ID OAuth do Google (pode ser digitado no app). */
    val googleClientId: String = "",
) {
    companion object {
        const val DEFAULT_TITLE = "\uD83C\uDF7F Descubra o MovieFlix!"
        const val DEFAULT_DESCRIPTION =
            "\uD83C\uDFAC Curte filmes e s\u00e9ries? Conhe\u00e7a o MovieFlix!\n" +
                "Assista a milhares de t\u00edtulos pelo celular, computador e TV.\n" +
                "\uD83D\uDCF2 Acesse: https://movieflix.velixir.run\n" +
                "#MovieFlix #Filmes #Series #YouTubeShorts #Entretenimento"
    }
}

/** Registro de uma publicacao concluida (historico). */
data class HistoryEntry(
    val videoName: String,
    val videoId: String,
    val title: String,
    val publishedAtMs: Long,
    val privacy: String,
)
