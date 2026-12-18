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
    private var appContext: Context? = null
    private var fileCallback: android.webkit.ValueCallback<Array<Uri>>? = null
    private val navGuard = InstagramNavigationGuard()

    /** Últimas URLs de navegação (sem query string) para diagnóstico. */
    private val _navLog = MutableStateFlow<List<String>>(emptyList())
    val navLog: StateFlow<List<String>> = _navLog.asStateFlow()

    private fun logNav(url: String?) {
        val clean = url?.substringBefore('?')?.substringBefore('#') ?: return
        _navLog.value = (_navLog.value + clean).takeLast(30)
    }

    /** Cria (ou devolve) a WebView configurada. */
    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: Context): WebView {
        webView?.let { return it }
        appContext = context.applicationContext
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
            userAgentString = userAgentString + " MovieFlixSocialBotPRO/3.1.2"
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
                return handleUrl(view, request?.url?.toString())
            }

            @Deprecated("Deprecated in API 24")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                return handleUrl(view, url)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                _loading.value = true
                _loadError.value = null
                _currentUrl.value = url ?: HOME_URL
                logNav(url)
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
                    val desc = error?.description ?: "erro de rede"
                    _loadError.value = if (desc.contains("ERR_UNKNOWN_URL_SCHEME", ignoreCase = true)) {
                        "O Instagram tentou abrir um link não suportado. Continue navegando pela página."
                    } else {
                        "Falha ao carregar: $desc"
                    }
                }
            }
        }
        wv.loadUrl(HOME_URL)
        webView = wv
        return wv
    }

    /**
     * Decide o que fazer com uma URL antes de entregá-la à WebView.
     * Retorna true quando a WebView NÃO deve carregar a URL (tratada aqui).
     */
    private fun handleUrl(view: WebView?, rawUrl: String?): Boolean {
        val installed = isInstagramInstalled()
        val current = _currentUrl.value
        val decision = navGuard.decide(rawUrl, installed, current, System.currentTimeMillis())
        logNav(rawUrl)
        return when (decision) {
            is UrlDecision.LoadInWebView -> {
                if (decision.url != rawUrl) {
                    _loadError.value = null
                    view?.loadUrl(decision.url)
                    true
                } else {
                    false
                }
            }
            is UrlDecision.OpenExternal -> {
                openExternal(decision.url, decision.packageName)
                true
            }
            is UrlDecision.OpenSystemHandler -> {
                openSystemHandler(decision.uri)
                true
            }
            is UrlDecision.Block -> {
                _loadError.value = decision.message
                true
            }
        }
    }

    private fun isInstagramInstalled(): Boolean {
        val ctx = appContext ?: return false
        return try {
            ctx.packageManager.getPackageInfo(INSTAGRAM_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun openExternal(url: String, packageName: String) {
        val ctx = appContext ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage(packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            _loadError.value = "Não foi possível abrir o aplicativo do Instagram. Continue pela versão web."
        }
    }

    private fun openSystemHandler(uri: String) {
        val ctx = appContext ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
        } catch (_: Exception) {
            _loadError.value = "Nenhum aplicativo disponível para abrir este link."
        }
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
        navGuard.reset()
        webView?.reload()
    }

    fun goBack(): Boolean {
        val wv = webView ?: return false
        if (wv.canGoBack()) {
            navGuard.reset()
            wv.goBack()
            return true
        }
        return false
    }

    fun load(url: String) {
        navGuard.reset()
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
