package run.vybe.app

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var splash: FrameLayout
    private lateinit var errorView: TextView

    private val localEntry = "file:///android_asset/www/index.html"
    private val apiBase = "https://movieflix.velixir.run/vybe/api"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#0B0B12")) }

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0B12"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                allowFileAccess = true
                allowContentAccess = true
                userAgentString = "$userAgentString VYBE-Android/1.0.0"
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("file:///android_asset/")) return false
                    // Links externos abrem no navegador; o app permanece na interface local.
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        true
                    } catch (e: Exception) { true }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    // A interface é local (assets); as chamadas de API relativas são
                    // redirecionadas para o backend do VYBE em produção.
                    view?.evaluateJavascript(
                        "(function(){var A='$apiBase';var f=window.fetch;" +
                        "window.fetch=function(u,o){try{var s=String(u);" +
                        "if(s.indexOf('file:///android_asset/www/api')===0){u=A+s.substring('file:///android_asset/www/api'.length);}" +
                        "else if(s.indexOf('./api')===0){u=A+s.substring(5);}" +
                        "else if(s.indexOf('api/')===0){u=A+'/'+s.substring(4);}" +
                        "}catch(e){}return f.call(window,u,o);};})();",
                        null
                    )
                    splash.visibility = View.GONE
                    errorView.visibility = View.GONE
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        splash.visibility = View.GONE
                        errorView.visibility = View.VISIBLE
                    }
                }
            }
            webChromeClient = WebChromeClient()
        }
        root.addView(webView, FrameLayout.LayoutParams(-1, -1))

        // Splash screen
        splash = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B0B12"))
            val logo = android.widget.ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.splash_logo)
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }
            val tagline = TextView(this@MainActivity).apply {
                text = "Connect Your World"
                textSize = 13f
                setTextColor(Color.parseColor("#9A9AB0"))
                gravity = android.view.Gravity.CENTER
            }
            val progress = ProgressBar(this@MainActivity).apply {
                isIndeterminate = true
            }
            val lpLogo = FrameLayout.LayoutParams(220, 220).apply { gravity = android.view.Gravity.CENTER }
            val lpTag = FrameLayout.LayoutParams(-1, -2).apply { gravity = android.view.Gravity.CENTER; topMargin = 300 }
            val lpProg = FrameLayout.LayoutParams(120, 120).apply { gravity = android.view.Gravity.CENTER; topMargin = 420 }
            addView(logo, lpLogo)
            addView(tagline, lpTag)
            addView(progress, lpProg)
        }
        root.addView(splash, FrameLayout.LayoutParams(-1, -1))

        errorView = TextView(this).apply {
            text = "Não foi possível carregar a interface do VYBE."
            setTextColor(Color.parseColor("#F2F2F7"))
            textSize = 16f
            gravity = android.view.Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(errorView, FrameLayout.LayoutParams(-1, -1))

        setContentView(root)
        webView.loadUrl(localEntry)
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
