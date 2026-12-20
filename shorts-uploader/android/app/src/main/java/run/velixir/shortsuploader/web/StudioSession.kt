package run.velixir.shortsuploader.web

import android.webkit.CookieManager

/**
 * Sessao do YouTube Studio.
 *
 * O login e feito no navegador embutido (pagina oficial do Google) e a sessao
 * fica no cookie jar do WebView. Aqui so verificamos se existem os cookies de
 * autenticacao do Google para o dominio do YouTube Studio.
 */
object StudioSession {

    private const val STUDIO_URL = "https://studio.youtube.com"

    fun isLoggedIn(): Boolean {
        val cookies = try {
            CookieManager.getInstance().getCookie(STUDIO_URL)
        } catch (_: Throwable) {
            null
        } ?: return false
        // Cookies de sessao autenticada do Google (SID / SAPISID / __Secure-3PSID).
        return cookies.contains("SAPISID=") ||
            cookies.contains("__Secure-3PSID=") ||
            cookies.contains("SID=")
    }

    fun flush() {
        try {
            CookieManager.getInstance().flush()
        } catch (_: Throwable) {
        }
    }
}
