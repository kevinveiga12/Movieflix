package run.velixir.socialbotpro.v3

/**
 * Política de navegação da WebView do Instagram.
 *
 * Regras:
 *  - https:// (e http://, promovido para https) carrega dentro da WebView;
 *  - intent:// é interpretado com segurança: só aceita action VIEW, host do
 *    Instagram e (quando presente) o pacote com.instagram.android;
 *  - quando o Intent declara um destino https real (ex.: www.instagram.com/p/…),
 *    esse destino é usado — não se substitui indiscriminadamente pelo domínio
 *    principal;
 *  - applink.instagram.com é o host de deep link do app: NÃO tem equivalente web
 *    confiável. Reescrevê-lo para www.instagram.com faz o Instagram devolver o
 *    mesmo App Link e cria um loop infinito. Por isso ele é tratado como
 *    "sem alternativa https": a navegação atual é mantida e o usuário recebe
 *    uma mensagem clara;
 *  - esquemas perigosos (javascript:, file:, content:, data:, blob:, about:)
 *    são sempre bloqueados;
 *  - tel: e mailto: só abrem o discador/cliente de e-mail do sistema;
 *  - qualquer outro esquema ou intent malformado é bloqueado com mensagem.
 *
 * [InstagramNavigationGuard] adiciona proteção contra ciclos: URLs repetidas,
 * redirecionamentos circulares e excesso de redirecionamentos consecutivos.
 *
 * Classes puras (sem imports Android) para serem testáveis em JVM.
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

        // applink.instagram.com é o host de deep link do app. Não existe
        // equivalente web confiável: reescrever para www.instagram.com faz o
        // Instagram devolver o mesmo App Link (loop). Mantém a página atual.
        if (host == "applink.instagram.com") {
            return UrlDecision.Block(
                "O Instagram pediu para abrir o aplicativo oficial. " +
                    "A navegação continua na versão web — toque em Voltar ou Atualizar para seguir.",
            )
        }

        // Destino https efetivamente declarado no Intent (ex.: www.instagram.com/p/…).
        val rest = dataPart.removePrefix(host)
        val httpsUrl = "https://$host$rest"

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

/**
 * Guarda de navegação contra loops de redirecionamento.
 *
 * Mantém as últimas URLs processadas e o número de redirecionamentos
 * consecutivos. É pura e determinística: recebe o instante em milissegundos.
 */
class InstagramNavigationGuard(
    private val maxConsecutiveRedirects: Int = 3,
    private val windowMs: Long = 10_000L,
) {
    private val recent = ArrayDeque<Pair<String, Long>>()
    private var consecutiveRedirects = 0
    private var lastRedirectAt = 0L

    /** Registra uma navegação legítima (ex.: ação do usuário) e zera o contador. */
    fun reset() {
        recent.clear()
        consecutiveRedirects = 0
        lastRedirectAt = 0L
    }

    /**
     * Aplica a política e a proteção contra ciclos.
     *
     * @param currentUrl URL atualmente carregada na WebView (pode ser null).
     * @param nowMs instante atual em milissegundos.
     */
    fun decide(
        rawUrl: String?,
        instagramInstalled: Boolean,
        currentUrl: String?,
        nowMs: Long,
    ): UrlDecision {
        val base = InstagramUrlPolicy.decide(rawUrl, instagramInstalled)
        if (base !is UrlDecision.LoadInWebView) return base

        val target = base.url
        val current = currentUrl?.trim().orEmpty()

        // Já estamos nessa URL: não recarregar (evita o ciclo loadUrl → intent → loadUrl).
        if (current.isNotEmpty() && sameUrl(current, target)) {
            return UrlDecision.Block(
                "O Instagram redirecionou para a mesma página. Navegação interrompida para evitar um loop.",
            )
        }

        // URL processada há pouco tempo: não repetir.
        prune(nowMs)
        if (recent.any { sameUrl(it.first, target) }) {
            return UrlDecision.Block(
                "O Instagram repetiu o mesmo redirecionamento. Navegação interrompida para evitar um loop.",
            )
        }

        // Limite de redirecionamentos consecutivos.
        if (nowMs - lastRedirectAt <= windowMs) {
            consecutiveRedirects += 1
        } else {
            consecutiveRedirects = 1
        }
        lastRedirectAt = nowMs
        if (consecutiveRedirects > maxConsecutiveRedirects) {
            return UrlDecision.Block(
                "O Instagram entrou em um ciclo de redirecionamento. " +
                    "Navegação interrompida — toque em Atualizar para tentar novamente.",
            )
        }

        recent.addLast(target to nowMs)
        return base
    }

    private fun prune(nowMs: Long) {
        while (recent.isNotEmpty() && nowMs - recent.first().second > windowMs) {
            recent.removeFirst()
        }
    }

    private fun sameUrl(a: String, b: String): Boolean {
        val na = normalize(a)
        val nb = normalize(b)
        return na == nb
    }

    private fun normalize(url: String): String {
        val noFragment = url.substringBefore('#')
        val noScheme = noFragment.removePrefix("https://").removePrefix("http://")
        val host = noScheme.substringBefore('/').lowercase().removePrefix("www.")
        val path = noScheme.substringAfter('/', "")
        val cleanPath = path.substringBefore('?').trimEnd('/')
        val query = path.substringAfter('?', "")
        return if (query.isEmpty()) "$host/$cleanPath" else "$host/$cleanPath?$query"
    }
}
