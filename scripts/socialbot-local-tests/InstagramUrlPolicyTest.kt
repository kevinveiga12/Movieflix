import run.velixir.socialbotpro.v3.*

private var failures = 0
private var checks = 0

private fun check(name: String, cond: Boolean, detail: String = "") {
    checks++
    if (cond) println("  OK   $name")
    else { failures++; println("  FAIL $name ${if (detail.isNotEmpty()) "— $detail" else ""}") }
}

fun main() {
    println("== InstagramUrlPolicy 3.0.2 ==")
    val applink = "intent://applink.instagram.com/?ig_mid=ABC#Intent;action=android.intent.action.VIEW;scheme=https;end"

    // 1. HTTPS normal
    val https = InstagramUrlPolicy.decide("https://www.instagram.com/reel/123/", false)
    check("https carrega na WebView", https == UrlDecision.LoadInWebView("https://www.instagram.com/reel/123/"), https.toString())
    val http = InstagramUrlPolicy.decide("http://www.instagram.com/", false)
    check("http promovido para https", http == UrlDecision.LoadInWebView("https://www.instagram.com/"), http.toString())

    // 2. intent:// applink NÃO é reescrito para www (causa do loop)
    val d1 = InstagramUrlPolicy.decide(applink, false)
    check("intent applink não vira www.instagram.com", d1 is UrlDecision.Block, d1.toString())
    val d2 = InstagramUrlPolicy.decide(applink, true)
    check("intent applink com Instagram instalado também não recarrega", d2 is UrlDecision.Block, d2.toString())

    // 3. intent com destino https declarado usa o destino real
    val real = "intent://www.instagram.com/p/ABC123/#Intent;action=android.intent.action.VIEW;scheme=https;end"
    val dr = InstagramUrlPolicy.decide(real, false)
    check("intent com destino https usa o destino declarado",
        dr == UrlDecision.LoadInWebView("https://www.instagram.com/p/ABC123/"), dr.toString())

    // 4. intent malformado
    check("intent:// vazio bloqueado", InstagramUrlPolicy.decide("intent://", false) is UrlDecision.Block)
    check("intent sem #Intent bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/x", false) is UrlDecision.Block)
    check("intent sem host bloqueado", InstagramUrlPolicy.decide("intent://#Intent;end", false) is UrlDecision.Block)

    // 5. esquema desconhecido / perigoso
    check("esquema desconhecido bloqueado", InstagramUrlPolicy.decide("foo://bar", false) is UrlDecision.Block)
    check("javascript: bloqueado", InstagramUrlPolicy.decide("javascript:alert(1)", false) is UrlDecision.Block)
    check("file:// bloqueado", InstagramUrlPolicy.decide("file:///etc/passwd", false) is UrlDecision.Block)
    check("content:// bloqueado", InstagramUrlPolicy.decide("content://x/y", false) is UrlDecision.Block)
    check("tel: vai para o discador", InstagramUrlPolicy.decide("tel:+5511999999999", false) is UrlDecision.OpenSystemHandler)
    check("mailto: vai para o e-mail", InstagramUrlPolicy.decide("mailto:a@b.com", false) is UrlDecision.OpenSystemHandler)

    // 6. Instagram instalado vs não instalado (intent sem alternativa https)
    val deep = "intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=instagram;end"
    val inst = InstagramUrlPolicy.decide(deep, true)
    check("sem alternativa https + instalado = abre app oficial", inst is UrlDecision.OpenExternal && (inst as UrlDecision.OpenExternal).packageName == InstagramUrlPolicy.INSTAGRAM_PACKAGE, inst.toString())
    val noinst = InstagramUrlPolicy.decide(deep, false)
    check("sem alternativa https + não instalado = bloqueia com mensagem", noinst is UrlDecision.Block, noinst.toString())

    // 7. destinos não autorizados
    check("intent para outro pacote bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=https;package=com.evil.app;end", true) is UrlDecision.Block)
    check("intent para outro host bloqueado", InstagramUrlPolicy.decide("intent://evil.com/#Intent;action=android.intent.action.VIEW;scheme=https;end", true) is UrlDecision.Block)
    check("intent com ação não-VIEW bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/#Intent;action=android.intent.action.SEND;scheme=https;end", true) is UrlDecision.Block)
    check("intent com componente externo bloqueado", InstagramUrlPolicy.decide("intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=https;component=com.evil/.X;end", true) is UrlDecision.Block)

    // 8. navegação normal depois
    val after = InstagramUrlPolicy.decide("https://www.instagram.com/explore/", false)
    check("navegação normal após redirecionamento", after is UrlDecision.LoadInWebView, after.toString())
    check("url vazia bloqueada", InstagramUrlPolicy.decide("", false) is UrlDecision.Block)
    check("url nula bloqueada", InstagramUrlPolicy.decide(null, false) is UrlDecision.Block)

    println("== InstagramNavigationGuard ==")
    val g = InstagramNavigationGuard(maxConsecutiveRedirects = 3, windowMs = 10_000L)
    val t0 = 1_000_000L

    // 1. abertura normal
    val n1 = g.decide("https://www.instagram.com/", false, null, t0)
    check("abertura normal permitida", n1 is UrlDecision.LoadInWebView, n1.toString())

    // 2. retorno repetido do mesmo intent
    val r1 = g.decide(applink, false, "https://www.instagram.com/", t0 + 100)
    check("intent applink repetido bloqueado", r1 is UrlDecision.Block, r1.toString())

    // 3. repetição da mesma URL já carregada
    val same = g.decide("https://www.instagram.com/", false, "https://www.instagram.com/", t0 + 200)
    check("mesma URL atual não recarrega", same is UrlDecision.Block, same.toString())

    // 4. redirecionamento circular entre dois destinos
    val g2 = InstagramNavigationGuard(maxConsecutiveRedirects = 3, windowMs = 10_000L)
    val a = g2.decide("https://www.instagram.com/a/", false, "https://www.instagram.com/", t0)
    val b = g2.decide("https://www.instagram.com/b/", false, "https://www.instagram.com/a/", t0 + 100)
    val a2 = g2.decide("https://www.instagram.com/a/", false, "https://www.instagram.com/b/", t0 + 200)
    check("A→B permitido", a is UrlDecision.LoadInWebView, a.toString())
    check("B→A permitido", b is UrlDecision.LoadInWebView, b.toString())
    check("A→B→A (circular) bloqueado", a2 is UrlDecision.Block, a2.toString())

    // 5. limite de redirecionamentos consecutivos
    val g3 = InstagramNavigationGuard(maxConsecutiveRedirects = 2, windowMs = 10_000L)
    val c1 = g3.decide("https://www.instagram.com/1/", false, null, t0)
    val c2 = g3.decide("https://www.instagram.com/2/", false, "https://www.instagram.com/1/", t0 + 100)
    val c3 = g3.decide("https://www.instagram.com/3/", false, "https://www.instagram.com/2/", t0 + 200)
    check("1º redirecionamento permitido", c1 is UrlDecision.LoadInWebView, c1.toString())
    check("2º redirecionamento permitido", c2 is UrlDecision.LoadInWebView, c2.toString())
    check("3º redirecionamento acima do limite bloqueado", c3 is UrlDecision.Block, c3.toString())

    // 6. reset (ação do usuário) libera a navegação
    g3.reset()
    val c4 = g3.decide("https://www.instagram.com/4/", false, "https://www.instagram.com/3/", t0 + 300)
    check("após reset navegação legítima permitida", c4 is UrlDecision.LoadInWebView, c4.toString())

    // 7. navegação legítima não é bloqueada
    val g4 = InstagramNavigationGuard()
    val l1 = g4.decide("https://www.instagram.com/explore/", false, "https://www.instagram.com/", t0)
    val l2 = g4.decide("https://www.instagram.com/reel/1/", false, "https://www.instagram.com/explore/", t0 + 500)
    check("navegação legítima 1 permitida", l1 is UrlDecision.LoadInWebView, l1.toString())
    check("navegação legítima 2 permitida", l2 is UrlDecision.LoadInWebView, l2.toString())

    // 8. normalização: www vs sem www, barra final
    val g5 = InstagramNavigationGuard()
    val s1 = g5.decide("https://www.instagram.com/explore", false, "https://instagram.com/explore/", t0)
    check("mesma URL com/sem www e barra é detectada", s1 is UrlDecision.Block, s1.toString())

    println("== $checks verificações, $failures falhas ==")
    if (failures > 0) kotlin.system.exitProcess(1)
}
