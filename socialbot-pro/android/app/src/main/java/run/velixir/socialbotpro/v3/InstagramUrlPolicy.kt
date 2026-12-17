package run.velixir.socialbotpro.v3

/**
 * Política de navegação da WebView do Instagram.
 *
 * Regras:
 *  - https:// (e http://, promovido para https) carrega dentro da WebView;
 *  - intent:// é interpretado com segurança: só aceita action VIEW, host do
 *    Instagram e (quando presente) o pacote com.instagram.android. Quando o
 *    intent traz um esquema https equivalente, a navegação continua na WebView
 *    (applink.instagram.com é reescrito para www.instagram.com);
 *  - esquemas perigosos (javascript:, file:, content:, data:, blob:, about:)
 *    são sempre bloqueados;
 *  - tel: e mailto: só abrem o discador/cliente de e-mail do sistema;
 *  - qualquer outro esquema ou intent malformado é bloqueado com mensagem.
 *
 * Classe pura (sem imports Android) para ser testável em JVM.
 */
sealed class UrlDecision {
    /** Carregar a URL dentro da WebView. */
    data class LoadInWebView(val url: String) : UrlDecision()

    /** Abrir um app externo permitido (somente https + pacote do Instagram). */
    data class OpenExternal(val url: String, val packageName: String) : UrlDecision()

    /** Abrir discador / cliente de e-mail do sistema. */
    data class OpenSystemHandler(val uri: String) : UrlDecision()

    /** Bloquear e mostrar mensagem ao usuário. */
    data class Block(val message: String) : UrlDecision()
}

object InstagramUrlPolicy {

    const val INSTAGRAM_PACKAGE = "com.instagram.android"
    private const val ACTION_VIEW = "android.intent.action.VIEW"

    private val INSTAGRAM_HOSTS = setOf(
        "instagram.com",
        "www.instagram.com",
        "m.instagram.com",
        "applink.instagram.com",
        "l.instagram.com",
        "help.instagram.com",
        "business.facebook.com",
        "facebook.com",
        "www.facebook.com",
        "m.facebook.com",
    )

    private val BLOCKED_SCHEMES = setOf(
        "javascript", "file", "content", "data", "blob", "about", "chrome", "vbscript",
    )

    fun decide(rawUrl: String?, instagramInstalled: Boolean): UrlDecision {
        val url = rawUrl?.trim().orEmpty()
        if (url.isEmpty()) return UrlDecision.Block("Link inválido.")

        val scheme = url.substringBefore(':', "").lowercase()
        if (scheme.isEmpty()) return UrlDecision.Block("Link inválido.")

        return when (scheme) {
            "https" -> UrlDecision.LoadInWebView(url)
            "http" -> UrlDecision.LoadInWebView("https://" + url.removePrefix("http://"))
            "intent" -> decideIntent(url, instagramInstalled)
            "tel", "mailto" -> UrlDecision.OpenSystemHandler(url)
            in BLOCKED_SCHEMES -> UrlDecision.Block(
                "Este tipo de link não pode ser aberto por segurança.",
            )
            else -> UrlDecision.Block(
                "O Instagram tentou abrir um link não suportado ($scheme://). " +
                    "Continue navegando pela página do Instagram.",
            )
        }
    }

    private fun decideIntent(rawUrl: String, instagramInstalled: Boolean): UrlDecision {
        // Formato: intent://host/path?query#Intent;scheme=https;package=...;action=...;end
        val body = rawUrl.removePrefix("intent://")
        if (body.isEmpty() || body == rawUrl) return malformed()

        val hashIndex = body.indexOf("#Intent")
        if (hashIndex <= 0) return malformed()

        val dataPart = body.substring(0, hashIndex)
        val paramsPart = body.substring(hashIndex).removePrefix("#Intent").removePrefix(";")
        val params = paramsPart.split(';')
            .mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i).trim().lowercase() to part.substring(i + 1).trim()
            }
            .toMap()

        val host = dataPart.substringBefore('/').substringBefore('?').substringBefore('#').lowercase()
        if (host.isEmpty()) return malformed()

        val action = params["action"]
        if (action != null && action != ACTION_VIEW) {
            return UrlDecision.Block("O Instagram tentou executar uma ação não permitida.")
        }

        val pkg = params["package"]
        if (pkg != null && pkg != INSTAGRAM_PACKAGE) {
            return UrlDecision.Block("O Instagram tentou abrir outro aplicativo, o que não é permitido.")
        }

        val component = params["component"]
        if (component != null && !component.startsWith("$INSTAGRAM_PACKAGE/")) {
            return UrlDecision.Block("O Instagram tentou abrir um componente não permitido.")
        }

        if (!isInstagramHost(host)) {
            return UrlDecision.Block("O Instagram tentou abrir um destino externo não permitido.")
        }

        val scheme = params["scheme"]?.lowercase()
        if (scheme != null && scheme != "https" && scheme != "http" && scheme != "instagram") {
            return UrlDecision.Block("O Instagram tentou abrir um esquema não permitido.")
        }

        // applink.instagram.com é o host de deep link do app; na WebView o
        // equivalente web é www.instagram.com com o mesmo caminho/query.
        val webHost = if (host == "applink.instagram.com") "www.instagram.com" else host
        val rest = dataPart.removePrefix(host)
        val httpsUrl = "https://$webHost$rest"

        // Preferência: continuar na WebView com a URL https equivalente.
        if (scheme == null || scheme == "https" || scheme == "http") {
            return UrlDecision.LoadInWebView(httpsUrl)
        }

        // Sem alternativa https: só abre o app oficial se ele estiver instalado.
        return if (instagramInstalled) {
            UrlDecision.OpenExternal(httpsUrl, INSTAGRAM_PACKAGE)
        } else {
            UrlDecision.Block(
                "O Instagram pediu para abrir o aplicativo oficial, que não está instalado. " +
                    "Continue pela versão web.",
            )
        }
    }

    private fun malformed(): UrlDecision =
        UrlDecision.Block("O Instagram enviou um link inválido. Continue navegando pela página.")

    private fun isInstagramHost(host: String): Boolean {
        if (host in INSTAGRAM_HOSTS) return true
        return host.endsWith(".instagram.com") || host.endsWith(".facebook.com")
    }
}
