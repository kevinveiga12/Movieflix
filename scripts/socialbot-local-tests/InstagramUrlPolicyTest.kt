import run.velixir.socialbotpro.v3.*

private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (cond) println("  OK   $name")
    else { failures++; println("  FAIL $name ${if (detail.isNotEmpty()) "— $detail" else ""}") }
}

fun main() {
    println("== InstagramUrlPolicy ==")
    val applink = "intent://applink.instagram.com/?ig_mid=ABC#Intent;action=android.intent.action.VIEW;scheme=https;end"

    // 1. HTTPS normal
    val https = InstagramUrlPolicy.decide("https://www.instagram.com/reel/123/", false)
    check("https carrega na WebView", https == UrlDecision.LoadInWebView("https://www.instagram.com/reel/123/"), https.toString())
    val http = InstagramUrlPolicy.decide("http://www.instagram.com/", false)
    check("http promovido para https", http == UrlDecision.LoadInWebView("https://www.instagram.com/"), http.toString())

    // 2. intent:// do Instagram
    val d1 = InstagramUrlPolicy.decide(applink, false)
    check("intent applink vira https na WebView", d1 is UrlDecision.LoadInWebView && (d1 as UrlDecision.LoadInWebView).url.startsWith("https://www.instagram.com/") && d1.url.contains("ig_mid=ABC"), d1.toString())
    val d2 = InstagramUrlPolicy.decide(applink, true)
    check("intent applink com Instagram instalado continua na WebView", d2 is UrlDecision.LoadInWebView, d2.toString())

    // 3. intent malformado
    check("intent:// vazio bloqueado", InstagramUrlPolicy.decide("intent://", false) is UrlDecision.Block)
    check("intent sem #Intent bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/x", false) is UrlDecision.Block)
    check("intent sem host bloqueado", InstagramUrlPolicy.decide("intent://#Intent;end", false) is UrlDecision.Block)

    // 4. esquema desconhecido / perigoso
    check("esquema desconhecido bloqueado", InstagramUrlPolicy.decide("foo://bar", false) is UrlDecision.Block)
    check("javascript: bloqueado", InstagramUrlPolicy.decide("javascript:alert(1)", false) is UrlDecision.Block)
    check("file:// bloqueado", InstagramUrlPolicy.decide("file:///etc/passwd", false) is UrlDecision.Block)
    check("content:// bloqueado", InstagramUrlPolicy.decide("content://x/y", false) is UrlDecision.Block)
    check("tel: vai para o discador", InstagramUrlPolicy.decide("tel:+5511999999999", false) is UrlDecision.OpenSystemHandler)
    check("mailto: vai para o e-mail", InstagramUrlPolicy.decide("mailto:a@b.com", false) is UrlDecision.OpenSystemHandler)

    // 5/6. Instagram instalado vs não instalado (intent sem alternativa https)
    val deep = "intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=instagram;end"
    val inst = InstagramUrlPolicy.decide(deep, true)
    check("sem alternativa https + instalado = abre app oficial", inst is UrlDecision.OpenExternal && (inst as UrlDecision.OpenExternal).packageName == InstagramUrlPolicy.INSTAGRAM_PACKAGE, inst.toString())
    val noinst = InstagramUrlPolicy.decide(deep, false)
    check("sem alternativa https + não instalado = bloqueia com mensagem", noinst is UrlDecision.Block, noinst.toString())

    // 7. redirecionamento sem alternativa https
    check("intent para outro pacote bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=https;package=com.evil.app;end", true) is UrlDecision.Block)
    check("intent para outro host bloqueado", InstagramUrlPolicy.decide("intent://evil.com/#Intent;action=android.intent.action.VIEW;scheme=https;end", true) is UrlDecision.Block)
    check("intent com ação não-VIEW bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/#Intent;action=android.intent.action.SEND;scheme=https;end", true) is UrlDecision.Block)
    check("intent com componente externo bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=https;component=com.evil/.X;end", true) is UrlDecision.Block)

    // 8/10. retorno à WebView e navegação normal depois
    val after = InstagramUrlPolicy.decide("https://www.instagram.com/explore/", false)
    check("navegação normal após redirecionamento", after is UrlDecision.LoadInWebView, after.toString())

    // 9. sessão/cookies: a política não toca em cookies (verificação estrutural)
    check("url vazia bloqueada", InstagramUrlPolicy.decide("", false) is UrlDecision.Block)
    check("url nula bloqueada", InstagramUrlPolicy.decide(null, false) is UrlDecision.Block)

    println("== $checks verificações, $failures falhas ==")
    if (failures > 0) kotlin.system.exitProcess(1)
}
