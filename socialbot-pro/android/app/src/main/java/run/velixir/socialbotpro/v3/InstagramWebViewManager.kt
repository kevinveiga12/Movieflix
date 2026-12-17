package run.velixir.socialbotpro.v3

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ── INSTAGRAM WEBVIEW MANAGER ───────────────────────────────────────────────
 *
 * WebView integrada em https://www.instagram.com/ com:
 *  - JavaScript, DOM Storage e cookies persistentes (sessão salva pelo próprio
 *    Instagram no CookieManager do app — nada é copiado para logs/servidores);
 *  - navegação, histórico, voltar, atualizar, indicador de carregamento;
 *  - seleção de arquivos (galeria) via ValueCallback do WebChromeClient;
 *  - leitura de textos visíveis da página para o SessionStateMachine.
 *
 * NÃO usa Meta Developers, Facebook Login, OAuth da Meta ou Graph API.
 * NÃO armazena senha. NÃO contorna CAPTCHA/checkpoint.
 */
object InstagramWebViewManager {

    const val HOME_URL = "https://www.instagram.com/"
    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private val _progress = MutableStateFlow(0)
    val progress: StateFlow<Int> = _progress.asStateFlow()

    private val _currentUrl = MutableStateFlow(HOME_URL)
    val currentUrl: StateFlow<String> = _currentUrl.asStateFlow()

    private val _pageTexts = MutableStateFlow<List<String>>(emptyList())
    val pageTexts: StateFlow<List<String>> = _pageTexts.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()

    private var webView: WebView? = null
    private var fileCallback: android.webkit.ValueCallback<Array<Uri>>? = null

    /** Cria (ou devolve) a WebView configurada. */
    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: Context): WebView {
        webView?.let { return it }
        val wv = WebView(context)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = userAgentString + " MovieFlixSocialBotPRO/3.0"
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                _progress.value = newProgress
                _loading.value = newProgress < 100
            }

            override fun onShowFileChooser(
                view: WebView?,
                callback: android.webkit.ValueCallback<Array<Uri>>?,
                params: FileChooserParams?,
            ): Boolean {
                fileCallback = callback
                return try {
                    val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "image/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    (context as? android.app.Activity)?.startActivityForResult(intent, FILE_CHOOSER_REQUEST)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                // Mantém o Instagram dentro da WebView; links externos (ex.: ajuda)
                // também ficam na WebView para não sair do app.
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                _loading.value = true
                _loadError.value = null
                _currentUrl.value = url ?: HOME_URL
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                _loading.value = false
                _currentUrl.value = url ?: HOME_URL
                _canGoBack.value = view?.canGoBack() == true
                readPage(view)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?,
            ) {
                if (request?.isForMainFrame == true) {
                    _loading.value = false
                    _loadError.value = "Falha ao carregar: ${error?.description ?: "erro de rede"}"
                }
            }
        }
        wv.loadUrl(HOME_URL)
        webView = wv
        return wv
    }

    const val FILE_CHOOSER_REQUEST = 4103

    fun onFileChooserResult(uris: Array<Uri>?) {
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    /** Lê os textos visíveis da página (para classificar a sessão). */
    private fun readPage(view: WebView?) {
        view ?: return
        view.evaluateJavascript(
            "(function(){try{var t=document.body?document.body.innerText:'';return t.slice(0,4000);}catch(e){return '';}})()",
        ) { raw ->
            val text = raw
                ?.removePrefix("\"")
                ?.removeSuffix("\"")
                ?.replace("\\n", "\n")
                ?.replace("\\\"", "\"")
                ?: ""
            _pageTexts.value = text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.take(200)
        }
    }

    fun reload() {
        _loadError.value = null
        webView?.reload()
    }

    fun goBack(): Boolean {
        val wv = webView ?: return false
        if (wv.canGoBack()) {
            wv.goBack()
            return true
        }
        return false
    }

    fun load(url: String) {
        webView?.loadUrl(url)
    }

    fun hasSessionCookie(): Boolean {
        val cookies = CookieManager.getInstance().getCookie(HOME_URL) ?: return false
        return cookies.contains("sessionid=")
    }

    /** Sai da conta: limpa cookies e dados da WebView. */
    fun logout() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        webView?.clearCache(true)
        webView?.clearHistory()
        _pageTexts.value = emptyList()
        _currentUrl.value = HOME_URL
        webView?.loadUrl(HOME_URL)
    }

    fun destroy() {
        webView?.destroy()
        webView = null
    }
}
