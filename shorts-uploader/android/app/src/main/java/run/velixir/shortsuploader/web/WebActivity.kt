package run.velixir.shortsuploader.web

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import run.velixir.shortsuploader.publish.QueueEngine

/**
 * Navegador embutido para o login normal do Google e para o YouTube Studio.
 *
 * - Login: abre https://studio.youtube.com; o usuario digita Gmail/senha,
 *   faz 2FA/CAPTCHA normalmente na pagina oficial do Google. A sessao fica
 *   no cookie jar do WebView (persistente entre aberturas do app).
 * - Automacao: quando aberto em modo AUTOMATION, percorre a fila e tenta
 *   enviar cada video pelo proprio Studio, usando o seletor de arquivos do
 *   WebView para entregar o video da fila e preenchendo titulo/descricao.
 */
class WebActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingFileUri: Uri? = null

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val cb = fileCallback
        fileCallback = null
        if (cb == null) return@registerForActivityResult
        val uris = ArrayList<Uri>()
        val data = result.data
        if (data?.clipData != null) {
            val clip = data.clipData!!
            for (i in 0 until clip.itemCount) clip.getItemAt(i)?.uri?.let { uris.add(it) }
        } else if (data?.data != null) {
            uris.add(data.data!!)
        }
        cb.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(
            FrameLayout(this).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                addView(webView)
            },
        )

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = userAgentString.replace("; wv", "")
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                // Mantem o login dentro do WebView; links externos vao para o navegador.
                if (url.startsWith("https://accounts.google.com") ||
                    url.startsWith("https://studio.youtube.com") ||
                    url.startsWith("https://www.youtube.com") ||
                    url.startsWith("https://myaccount.google.com") ||
                    url.startsWith("https://consent.youtube.com")
                ) return false
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    true
                } catch (_: Exception) {
                    true
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                StudioSession.flush()
                if (url.startsWith("https://studio.youtube.com")) {
                    QueueEngine.onStudioPageLoaded(url)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = filePathCallback

                // Em modo automacao, entrega direto o video da fila.
                val auto = pendingFileUri
                if (auto != null) {
                    pendingFileUri = null
                    filePathCallback.onReceiveValue(arrayOf(auto))
                    fileCallback = null
                    return true
                }

                return try {
                    val intent = fileChooserParams.createIntent().apply {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    filePicker.launch(intent)
                    true
                } catch (_: Exception) {
                    fileCallback = null
                    false
                }
            }
        }

        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_LOGIN
        if (mode == MODE_AUTOMATION) {
            QueueEngine.attachAutomationWeb(webView, this) { uri ->
                pendingFileUri = uri
            }
            webView.loadUrl("https://studio.youtube.com")
        } else {
            webView.loadUrl("https://studio.youtube.com")
        }
    }

    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        if (::webView.isInitialized) {
            QueueEngine.detachAutomationWeb()
            webView.destroy()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_LOGIN = "login"
        const val MODE_AUTOMATION = "automation"
    }
}
