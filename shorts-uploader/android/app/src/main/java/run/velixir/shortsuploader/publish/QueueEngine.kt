package run.velixir.shortsuploader.publish

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import run.velixir.shortsuploader.data.HistoryEntry
import run.velixir.shortsuploader.data.ItemStatus
import run.velixir.shortsuploader.data.PublishSettings
import run.velixir.shortsuploader.data.QueueItem
import run.velixir.shortsuploader.data.SessionStore
import run.velixir.shortsuploader.data.VideoItem
import run.velixir.shortsuploader.web.StudioSession
import run.velixir.shortsuploader.web.WebActivity
import kotlin.coroutines.resume

/**
 * Motor da fila — vive fora da tela (escopo proprio + PublishService).
 *
 * A publicacao e feita pelo YouTube Studio aberto no WebView, usando a sessao
 * do login normal do Google (cookie jar do WebView). Cada video e entregue ao
 * seletor de arquivos do proprio Studio e o titulo/descricao/visibilidade sao
 * preenchidos na pagina. So marcamos PUBLISHED quando o Studio confirma
 * (URL do video ou texto de confirmacao); caso contrario o item falha com o
 * motivo real.
 */
object QueueEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var appContext: Context? = null
    private var job: Job? = null
    private var store: SessionStore? = null

    private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
    val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private var settings: PublishSettings = PublishSettings()

    var onStateChanged: ((List<QueueItem>, Boolean) -> Unit)? = null

    // ── WebView de automacao ────────────────────────────────────────────────

    private var webView: WebView? = null
    private var webContext: Context? = null
    private var fileUriProvider: ((Uri) -> Unit)? = null
    private var pageLoadedSignal: (() -> Unit)? = null

    fun attach(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        store = SessionStore(context.applicationContext)
        settings = store?.loadSettings() ?: PublishSettings()
        _history.value = store?.loadHistory() ?: emptyList()
        restore()
    }

    fun updateSettings(s: PublishSettings) {
        settings = s
        store?.saveSettings(s)
    }

    fun currentSettings(): PublishSettings = settings

    // ── Persistencia ────────────────────────────────────────────────────────

    private fun persist() {
        store?.saveQueue(_queue.value)
    }

    private fun restore() {
        val items = store?.loadQueue() ?: return
        if (items.isEmpty()) return
        _queue.value = items.map { item ->
            if (item.status == ItemStatus.UPLOADING) {
                item.copy(
                    status = ItemStatus.FAILED,
                    progress = -1,
                    error = "Interrompido quando o app foi fechado. Toque em \"Repetir erros\".",
                )
            } else item
        }
    }

    // ── Operacoes ───────────────────────────────────────────────────────────

    fun setQueue(items: List<QueueItem>) {
        _queue.value = items
        persist()
        notifyChanged()
    }

    fun clear() {
        if (_running.value) return
        _queue.value = emptyList()
        persist()
        notifyChanged()
    }

    fun clearMessage() {
        _message.value = null
    }

    fun postMessage(text: String) {
        _message.value = text
    }

    fun clearHistory() {
        store?.clearHistory()
        _history.value = emptyList()
    }

    private fun notifyChanged() {
        onStateChanged?.invoke(_queue.value, _running.value)
    }

    fun start(s2: PublishSettings) {
        if (_running.value) return
        if (_queue.value.isEmpty()) {
            _message.value = "A fila esta vazia."
            return
        }
        if (!StudioSession.isLoggedIn()) {
            _message.value = "Entre no YouTube primeiro (botao \"Entrar no YouTube\")."
            return
        }
        settings = s2
        _paused.value = false
        _running.value = true
        notifyChanged()

        val ctx = appContext ?: return
        PublishService.start(ctx)

        // Abre o Studio no WebView em modo automacao.
        val intent = Intent(ctx, WebActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(WebActivity.EXTRA_MODE, WebActivity.MODE_AUTOMATION)
        }
        try {
            ctx.startActivity(intent)
        } catch (e: Exception) {
            _running.value = false
            _message.value = "Nao foi possivel abrir o YouTube Studio: ${e.message}"
            notifyChanged()
            return
        }

        job = scope.launch {
            try {
                // Espera o WebView de automacao ficar pronto.
                val ready = withTimeoutOrNull(30_000) {
                    while (webView == null) delay(200)
                    true
                }
                if (ready == null) {
                    _message.value = "O YouTube Studio nao abriu. Verifique a conexao e tente de novo."
                    return@launch
                }

                while (isActive) {
                    if (_paused.value) {
                        delay(500)
                        continue
                    }
                    val idx = PublishQueue.nextPendingIndex(_queue.value)
                    if (idx < 0) break

                    val item = _queue.value[idx]
                    _queue.value = PublishQueue.markUploading(_queue.value, idx)
                    persist()
                    notifyChanged()

                    try {
                        val title = PublishQueue.effectiveTitle(
                            settings.defaultTitle, item.title, settings.addShortsHashtag,
                        )
                        val desc = PublishQueue.effectiveDescription(
                            settings.defaultDescription, item.description, settings.addShortsHashtag,
                        )
                        val videoId = uploadViaStudio(
                            video = item.video,
                            title = title,
                            description = desc,
                            privacy = settings.privacy,
                            onProgress = { pct ->
                                _queue.value = PublishQueue.markProgress(_queue.value, idx, pct)
                                notifyChanged()
                            },
                        )
                        _queue.value = PublishQueue.markPublished(_queue.value, idx, videoId)
                        val entry = HistoryEntry(
                            videoName = item.video.displayName,
                            videoId = videoId,
                            title = title,
                            publishedAtMs = System.currentTimeMillis(),
                            privacy = settings.privacy,
                        )
                        store?.addHistory(entry)
                        _history.value = store?.loadHistory() ?: _history.value
                    } catch (e: Exception) {
                        _queue.value = PublishQueue.markFailed(
                            _queue.value, idx, e.message ?: "Falha inesperada",
                        )
                    }
                    persist()
                    notifyChanged()

                    val hasMore = PublishQueue.nextPendingIndex(_queue.value) >= 0
                    if (hasMore && settings.intervalSeconds > 0) {
                        var waited = 0
                        while (waited < settings.intervalSeconds && isActive) {
                            if (!_paused.value) waited++
                            delay(1000)
                        }
                    }
                }
            } finally {
                _running.value = false
                _paused.value = false
                persist()
                notifyChanged()
            }
        }
    }

    fun pause() {
        if (_running.value) {
            _paused.value = true
            notifyChanged()
        }
    }

    fun resume() {
        if (_running.value) {
            _paused.value = false
            notifyChanged()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _running.value = false
        _paused.value = false
        _queue.value = _queue.value.map {
            if (it.status == ItemStatus.UPLOADING) it.copy(status = ItemStatus.PENDING, progress = -1) else it
        }
        persist()
        notifyChanged()
    }

    fun retryFailed(s2: PublishSettings) {
        if (_running.value) return
        if (!PublishQueue.hasFailed(_queue.value)) {
            _message.value = "Nenhum item falhou."
            return
        }
        _queue.value = PublishQueue.retryFailed(_queue.value)
        persist()
        start(s2)
    }

    // ── Ponte com o WebView ─────────────────────────────────────────────────

    fun attachAutomationWeb(view: WebView, context: Context, onFileUri: (Uri) -> Unit) {
        webView = view
        webContext = context
        fileUriProvider = onFileUri
    }

    fun detachAutomationWeb() {
        webView = null
        webContext = null
        fileUriProvider = null
    }

    fun onStudioPageLoaded(url: String) {
        pageLoadedSignal?.invoke()
    }

    private suspend fun evalJs(js: String): String {
        val view = webView ?: return ""
        return suspendCancellableCoroutine { cont ->
            try {
                view.evaluateJavascript(js) { value ->
                    if (cont.isActive) cont.resume(value ?: "")
                }
            } catch (e: Exception) {
                if (cont.isActive) cont.resume("")
            }
        }
    }

    private suspend fun waitForJs(js: String, timeoutMs: Long, pollMs: Long = 700): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val r = evalJs(js)
            if (r.contains("true")) return true
            delay(pollMs)
        }
        return false
    }

    /**
     * Envia um video pelo YouTube Studio.
     *
     * Passos: abre a pagina de upload, aciona o seletor de arquivos (o
     * WebChromeClient entrega o video da fila), preenche titulo/descricao,
     * escolhe a visibilidade, clica em Publicar e espera a confirmacao.
     */
    private suspend fun uploadViaStudio(
        video: VideoItem,
        title: String,
        description: String,
        privacy: String,
        onProgress: (Int) -> Unit,
    ): String {
        val view = webView ?: throw IllegalStateException("YouTube Studio nao esta aberto.")
        val ctx = webContext ?: throw IllegalStateException("Contexto indisponivel.")

        // 1. Vai para a pagina de upload do Studio.
        view.post { view.loadUrl("https://studio.youtube.com") }
        delay(2500)
        onProgress(5)

        // 2. Clica em "Criar" e depois em "Enviar videos" (abre o file chooser).
        val opened = waitForJs(
            """
            (function(){
              var btns = Array.from(document.querySelectorAll('button, tp-yt-paper-item, ytcp-button'));
              var create = btns.find(function(b){ return /criar|create/i.test((b.getAttribute('aria-label')||'') + ' ' + (b.textContent||'')); });
              if (create) { create.click(); return true; }
              return false;
            })()
            """.trimIndent(),
            timeoutMs = 20_000,
        )
        if (!opened) throw IllegalStateException("Nao encontrei o botao Criar no YouTube Studio. A pagina pode ter mudado ou o login expirou.")

        delay(1200)
        val uploadClicked = waitForJs(
            """
            (function(){
              var items = Array.from(document.querySelectorAll('tp-yt-paper-item, ytcp-ve, button, li'));
              var up = items.find(function(b){ return /enviar v[ií]deos|upload videos/i.test((b.textContent||'').trim()); });
              if (up) { up.click(); return true; }
              return false;
            })()
            """.trimIndent(),
            timeoutMs = 15_000,
        )
        if (!uploadClicked) throw IllegalStateException("Nao encontrei a opcao Enviar videos no YouTube Studio.")

        // 3. Entrega o arquivo ao seletor (o WebChromeClient usa o pendingFileUri).
        val uri = Uri.parse(video.uri)
        fileUriProvider?.invoke(uri)
        onProgress(15)

        // 4. Espera o dialogo de detalhes aparecer (campo de titulo).
        val dialog = waitForJs(
            """
            (function(){
              var t = document.querySelector('#textbox, ytcp-textarea, textarea, [contenteditable="true"]');
              return !!t;
            })()
            """.trimIndent(),
            timeoutMs = 60_000,
        )
        if (!dialog) throw IllegalStateException("O dialogo de envio do YouTube Studio nao apareceu. O arquivo pode nao ter sido aceito.")

        // 5. Preenche titulo e descricao.
        val titleJson = org.json.JSONObject.quote(title)
        val descJson = org.json.JSONObject.quote(description)
        evalJs(
            """
            (function(){
              function setVal(el, val){
                if(!el) return false;
                el.focus();
                if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') {
                  var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
                  var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
                  setter.call(el, val);
                  el.dispatchEvent(new Event('input', {bubbles:true}));
                  el.dispatchEvent(new Event('change', {bubbles:true}));
                } else {
                  el.textContent = val;
                  el.dispatchEvent(new InputEvent('input', {bubbles:true, inputType:'insertText', data:val}));
                }
                return true;
              }
              var titleEl = document.querySelector('#textbox') || document.querySelector('ytcp-social-suggestions-textbox #textbox') || document.querySelector('[contenteditable="true"]');
              setVal(titleEl, $titleJson);
              var boxes = Array.from(document.querySelectorAll('#textbox, [contenteditable="true"], textarea'));
              var descEl = boxes.length > 1 ? boxes[1] : null;
              if (descEl) setVal(descEl, $descJson);
              return true;
            })()
            """.trimIndent(),
        )
        onProgress(35)

        // 6. Visibilidade.
        val privacyLabel = when (privacy) {
            "unlisted" -> "Não listado|Nao listado|Unlisted"
            "private" -> "Privado|Private"
            else -> "Público|Publico|Public"
        }
        evalJs(
            """
            (function(){
              var re = new RegExp('($privacyLabel)', 'i');
              var els = Array.from(document.querySelectorAll('tp-yt-paper-radio-button, ytcp-radio-button, [role="radio"]'));
              var el = els.find(function(e){ return re.test((e.textContent||'').trim()); });
              if (el) { el.click(); return true; }
              return false;
            })()
            """.trimIndent(),
        )
        delay(800)

        // 7. Avanca pelas etapas e publica.
        for (step in 0..3) {
            val clicked = evalJs(
                """
                (function(){
                  var btns = Array.from(document.querySelectorAll('ytcp-button, button'));
                  var next = btns.find(function(b){
                    var t = (b.textContent||'').trim();
                    return /^(próximo|proximo|next|publicar|publish|salvar|save)$/i.test(t) && !b.disabled;
                  });
                  if (next) { next.click(); return true; }
                  return false;
                })()
                """.trimIndent(),
            )
            if (clicked.contains("true")) delay(1500)
        }
        onProgress(60)

        // 8. Espera a confirmacao: URL do video ou texto de publicado.
        val confirmed = waitForJs(
            """
            (function(){
              var u = location.href;
              if (/\/video\/[A-Za-z0-9_-]{6,}\/edit/.test(u)) return true;
              var txt = document.body ? document.body.innerText : '';
              if (/v[ií]deo publicado|video published|publicado com sucesso/i.test(txt)) return true;
              return false;
            })()
            """.trimIndent(),
            timeoutMs = 180_000,
            pollMs = 1500,
        )
        if (!confirmed) {
            throw IllegalStateException(
                "O YouTube Studio nao confirmou a publicacao de \"${video.displayName}\" dentro do tempo. " +
                    "Verifique o Studio manualmente; o item nao foi marcado como publicado.",
            )
        }
        onProgress(100)

        // 9. Extrai o ID do video da URL, se disponivel.
        val href = evalJs("location.href")
        val m = Regex("/video/([A-Za-z0-9_-]{6,})").find(href)
        return m?.groupValues?.get(1) ?: "confirmado-no-studio"
    }
}
