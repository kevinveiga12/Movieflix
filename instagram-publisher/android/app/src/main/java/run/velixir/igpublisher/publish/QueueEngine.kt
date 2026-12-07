package run.velixir.igpublisher.publish

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import run.velixir.igpublisher.data.IgSession
import run.velixir.igpublisher.data.ItemStatus
import run.velixir.igpublisher.data.PublishQuota
import run.velixir.igpublisher.data.QueueItem
import run.velixir.igpublisher.data.VideoItem
import java.io.File

/**
 * ── MOTOR DA FILA — VIVE FORA DA TELA ────────────────────────────────────────
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O DEFEITO QUE ESTE ARQUIVO CORRIGE
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * A fila rodava em `viewModelScope`. Isso parece razoável — o ViewModel
 * sobrevive à rotação de tela — mas NÃO sobrevive ao que realmente acontece:
 *
 *   • a pessoa aperta "voltar" e sai do app;
 *   • o Android mata o processo por falta de memória;
 *   • a tela é bloqueada e o sistema recolhe o app em segundo plano.
 *
 * Em qualquer um desses casos o `viewModelScope` é cancelado e a publicação
 * para no meio — pior ainda, o item que estava enviando fica travado em
 * `UPLOADING` para sempre, porque ninguém volta para marcá-lo como falho.
 *
 * O pedido é explícito: "a fila deve continuar funcionando mesmo quando o
 * administrador fecha a página ou bloqueia o celular".
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * A CORREÇÃO — DUAS PEÇAS
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   1. Este `object` tem o SEU PRÓPRIO `CoroutineScope`, com `SupervisorJob`.
 *      Ele não pertence a nenhuma tela: sobrevive enquanto o processo viver.
 *
 *   2. `PublishService` é um serviço em primeiro plano. Ele impede o Android de
 *      matar o processo enquanto a fila roda, e mostra o progresso na barra de
 *      notificações. Sem ele, o escopo sobreviveria à tela mas não ao sistema.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * PERSISTÊNCIA — POR QUE GRAVAR EM DISCO
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * Serviço em primeiro plano reduz muito a chance de o processo morrer, mas não
 * a elimina (o usuário pode "forçar parada", o aparelho pode reiniciar). A fila
 * é gravada em JSON a cada mudança de estado, então ao reabrir o app o
 * administrador vê exatamente onde parou — inclusive os já publicados, com o
 * `media_id`, para não repostar.
 *
 * O que NÃO é gravado: o token. Ele continua só no `SessionStore` cifrado.
 */
object QueueEngine {

    /**
     * Escopo próprio, com `SupervisorJob`.
     *
     * `SupervisorJob` porque uma falha em um item não pode derrubar o motor
     * inteiro — a regra da fila é justamente "falhou um, segue o próximo".
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var appContext: Context? = null
    private var job: Job? = null

    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
    val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _quota = MutableStateFlow<PublishQuota?>(null)
    val quota: StateFlow<PublishQuota?> = _quota.asStateFlow()

    /** Legenda padrão do lote (usada pelos itens que não têm legenda própria). */
    private var batchCaption: String = ""

    /**
     * Aviso de mudança de estado, para o serviço atualizar a notificação.
     *
     * É um callback simples em vez de um `Flow` porque o serviço só precisa
     * redesenhar a notificação — não precisa de histórico nem de operadores.
     */
    var onStateChanged: ((List<QueueItem>, Boolean) -> Unit)? = null

    /** Liga o motor ao contexto do app e restaura a fila salva. Idempotente. */
    fun attach(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        restore()
    }

    // ── Persistência ─────────────────────────────────────────────────────────

    private fun file(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, "publish-queue.json")
    }

    private fun persist() {
        val f = file() ?: return
        try {
            val arr = JSONArray()
            _queue.value.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("uri", item.video.uri)
                        put("name", item.video.displayName)
                        put("size", item.video.sizeBytes)
                        put("duration", item.video.durationMs)
                        put("status", item.status.name)
                        put("progress", item.progress)
                        put("error", item.error ?: JSONObject.NULL)
                        put("mediaId", item.mediaId ?: JSONObject.NULL)
                        put("caption", item.caption ?: JSONObject.NULL)
                        put("permalink", item.permalink ?: JSONObject.NULL)
                    },
                )
            }
            val root = JSONObject().apply {
                put("caption", batchCaption)
                put("items", arr)
            }
            f.writeText(root.toString())
        } catch (_: Exception) {
            // Disco cheio ou permissão: a fila continua em memória. Não é
            // motivo para interromper uma publicação em andamento.
        }
    }

    private fun restore() {
        val f = file() ?: return
        if (!f.exists()) return
        try {
            val root = JSONObject(f.readText())
            batchCaption = root.optString("caption", "")
            val arr = root.optJSONArray("items") ?: return
            val items = ArrayList<QueueItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val status = runCatching {
                    ItemStatus.valueOf(o.optString("status", "PENDING"))
                }.getOrDefault(ItemStatus.PENDING)

                /*
                  Um item que estava UPLOADING/PROCESSING quando o processo
                  morreu não tem como ser retomado: o container do Instagram
                  ficou órfão e o upload parcial não é reaproveitável. Marcamos
                  como FAILED com motivo explícito, para o administrador poder
                  repetir — em vez de deixar um item travado que nunca termina.
                */
                val recovered = when (status) {
                    ItemStatus.UPLOADING, ItemStatus.PROCESSING -> ItemStatus.FAILED
                    else -> status
                }
                val error = if (recovered == ItemStatus.FAILED && o.isNull("error")) {
                    "Interrompido quando o app foi fechado. Toque em \"Repetir os que falharam\"."
                } else {
                    if (o.isNull("error")) null else o.optString("error")
                }

                items.add(
                    QueueItem(
                        video = VideoItem(
                            uri = o.optString("uri"),
                            displayName = o.optString("name"),
                            sizeBytes = o.optLong("size"),
                            durationMs = o.optLong("duration"),
                        ),
                        status = recovered,
                        progress = o.optInt("progress", -1),
                        error = error,
                        mediaId = if (o.isNull("mediaId")) null else o.optString("mediaId"),
                        caption = if (o.isNull("caption")) null else o.optString("caption"),
                        permalink = if (o.isNull("permalink")) null else o.optString("permalink"),
                    ),
                )
            }
            _queue.value = items
        } catch (_: Exception) {
            // Arquivo corrompido: começa vazio em vez de travar o app.
        }
    }

    // ── Operações da fila ────────────────────────────────────────────────────

    fun setQueue(items: List<QueueItem>, caption: String) {
        batchCaption = caption
        _queue.value = items
        persist()
        notifyChanged()
    }

    fun setItemCaption(index: Int, caption: String?) {
        _queue.value = PublishQueue.setCaption(_queue.value, index, caption)
        persist()
        notifyChanged()
    }

    fun clear() {
        if (_running.value) return
        _queue.value = emptyList()
        batchCaption = ""
        persist()
        notifyChanged()
    }

    fun clearMessage() {
        _message.value = null
    }

    fun postMessage(text: String) {
        _message.value = text
    }

    private fun notifyChanged() {
        onStateChanged?.invoke(_queue.value, _running.value)
    }

    // ── Execução ─────────────────────────────────────────────────────────────

    /**
     * Publica a fila inteira, um por vez.
     *
     * Roda no escopo do motor, não no da tela. `PublishService` mantém o
     * processo vivo enquanto isto acontece.
     */
    fun start(session: IgSession, caption: String) {
        if (_running.value) return
        if (_queue.value.isEmpty()) {
            _message.value = "A fila está vazia."
            return
        }
        val effective = caption.trim()
        if (effective.isEmpty() && _queue.value.none { !it.caption.isNullOrBlank() }) {
            _message.value = "Escreva a legenda que será usada nos posts."
            return
        }

        batchCaption = effective
        _running.value = true
        notifyChanged()

        job = scope.launch {
            val publisher = InstagramPublisher(appContext ?: return@launch, session)
            try {
                /*
                  Cota consultada AGORA, não no início da tela: entre montar a
                  fila e apertar publicar a conta pode ter postado por outro
                  caminho. Se a cota disser que não cabe mais nada, paramos com
                  uma mensagem clara em vez de bater num 429 no primeiro item.
                */
                val q = publisher.fetchQuota()
                _quota.value = q
                if (q != null && q.exhausted) {
                    _message.value =
                        "O Instagram já usou a cota de publicação desta conta " +
                            "(${q.used}/${q.total}). Tente novamente mais tarde."
                    return@launch
                }

                while (true) {
                    val idx = PublishQueue.nextPendingIndex(_queue.value)
                    if (idx < 0) break

                    val item = _queue.value[idx]
                    _queue.value = PublishQueue.markUploading(_queue.value, idx)
                    persist()
                    notifyChanged()

                    try {
                        val result = publisher.publishReel(
                            videoUri = item.video.uri,
                            caption = item.effectiveCaption(batchCaption),
                            onProgress = { pct ->
                                _queue.value = PublishQueue.markProgress(_queue.value, idx, pct)
                                notifyChanged()
                            },
                        )
                        _queue.value = PublishQueue.markPublished(
                            _queue.value,
                            idx,
                            result.mediaId,
                            result.permalink,
                        )
                    } catch (e: PublishException) {
                        // Falhou: registra o motivo e SEGUE para o próximo.
                        _queue.value = PublishQueue.markFailed(_queue.value, idx, e.message ?: "Erro")
                    } catch (e: Exception) {
                        _queue.value = PublishQueue.markFailed(
                            _queue.value,
                            idx,
                            e.message ?: "Falha inesperada",
                        )
                    }
                    persist()
                    notifyChanged()
                }
            } finally {
                _running.value = false
                _quota.value = publisher.fetchQuota() ?: _quota.value
                persist()
                notifyChanged()
            }
        }
    }

    /** Devolve os que falharam para a fila e publica de novo — sem repetir os publicados. */
    fun retryFailed(session: IgSession, caption: String) {
        if (_running.value) return
        if (!PublishQueue.hasFailed(_queue.value)) {
            _message.value = "Nenhum item falhou."
            return
        }
        _queue.value = PublishQueue.retryFailed(_queue.value)
        persist()
        start(session, caption)
    }

    /** Consulta a cota real. Silenciosa: `null` significa "não sei". */
    fun refreshQuota(session: IgSession) {
        scope.launch {
            val ctx = appContext ?: return@launch
            _quota.value = InstagramPublisher(ctx, session).fetchQuota()
        }
    }
}
