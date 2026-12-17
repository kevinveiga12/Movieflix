package run.velixir.socialbotpro.v3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstagramUrlPolicyTest {

    private val applink =
        "intent://applink.instagram.com/?ig_mid=ABC#Intent;action=android.intent.action.VIEW;scheme=https;end"

    @Test
    fun httpsLoadsInWebView() {
        val d = InstagramUrlPolicy.decide("https://www.instagram.com/reel/123/", false)
        assertEquals(UrlDecision.LoadInWebView("https://www.instagram.com/reel/123/"), d)
    }

    @Test
    fun httpIsPromotedToHttps() {
        val d = InstagramUrlPolicy.decide("http://www.instagram.com/", false)
        assertEquals(UrlDecision.LoadInWebView("https://www.instagram.com/"), d)
    }

    @Test
    fun applinkIntentIsNotRewrittenToWww() {
        // applink.instagram.com não tem equivalente web: reescrever para
        // www.instagram.com faz o Instagram devolver o mesmo App Link (loop).
        assertTrue(InstagramUrlPolicy.decide(applink, false) is UrlDecision.Block)
        assertTrue(InstagramUrlPolicy.decide(applink, true) is UrlDecision.Block)
    }

    @Test
    fun intentWithDeclaredHttpsDestinationUsesIt() {
        val real = "intent://www.instagram.com/p/ABC123/#Intent;action=android.intent.action.VIEW;scheme=https;end"
        assertEquals(
            UrlDecision.LoadInWebView("https://www.instagram.com/p/ABC123/"),
            InstagramUrlPolicy.decide(real, false),
        )
    }

    @Test
    fun guardBlocksRepeatedUrlAndCircularRedirects() {
        val g = InstagramNavigationGuard(maxConsecutiveRedirects = 3, windowMs = 10_000L)
        val t = 1_000_000L
        assertTrue(g.decide("https://www.instagram.com/", false, null, t) is UrlDecision.LoadInWebView)
        assertTrue(g.decide("https://www.instagram.com/", false, "https://www.instagram.com/", t + 100) is UrlDecision.Block)
        assertTrue(g.decide("https://www.instagram.com/a/", false, "https://www.instagram.com/", t + 200) is UrlDecision.LoadInWebView)
        assertTrue(g.decide("https://www.instagram.com/b/", false, "https://www.instagram.com/a/", t + 300) is UrlDecision.LoadInWebView)
        assertTrue(g.decide("https://www.instagram.com/a/", false, "https://www.instagram.com/b/", t + 400) is UrlDecision.Block)
    }

    @Test
    fun guardBlocksTooManyConsecutiveRedirects() {
        val g = InstagramNavigationGuard(maxConsecutiveRedirects = 2, windowMs = 10_000L)
        val t = 1_000_000L
        assertTrue(g.decide("https://www.instagram.com/1/", false, null, t) is UrlDecision.LoadInWebView)
        assertTrue(g.decide("https://www.instagram.com/2/", false, "https://www.instagram.com/1/", t + 100) is UrlDecision.LoadInWebView)
        assertTrue(g.decide("https://www.instagram.com/3/", false, "https://www.instagram.com/2/", t + 200) is UrlDecision.Block)
        g.reset()
        assertTrue(g.decide("https://www.instagram.com/4/", false, "https://www.instagram.com/3/", t + 300) is UrlDecision.LoadInWebView)
    }

    @Test
    fun malformedIntentIsBlocked() {
        assertTrue(InstagramUrlPolicy.decide("intent://", false) is UrlDecision.Block)
        assertTrue(InstagramUrlPolicy.decide("intent://instagram.com/x", false) is UrlDecision.Block)
        assertTrue(InstagramUrlPolicy.decide("intent://#Intent;end", false) is UrlDecision.Block)
    }

    @Test
    fun unknownSchemeIsBlocked() {
        assertTrue(InstagramUrlPolicy.decide("foo://bar", false) is UrlDecision.Block)
        assertTrue(InstagramUrlPolicy.decide("javascript:alert(1)", false) is UrlDecision.Block)
        assertTrue(InstagramUrlPolicy.decide("file:///etc/passwd", false) is UrlDecision.Block)
        assertTrue(InstagramUrlPolicy.decide("content://x/y", false) is UrlDecision.Block)
    }

    @Test
    fun intentToOtherPackageIsBlocked() {
        val evil = "intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=https;package=com.evil.app;end"
        assertTrue(InstagramUrlPolicy.decide(evil, true) is UrlDecision.Block)
    }

    @Test
    fun intentToOtherHostIsBlocked() {
        val evil = "intent://evil.com/#Intent;action=android.intent.action.VIEW;scheme=https;end"
        assertTrue(InstagramUrlPolicy.decide(evil, true) is UrlDecision.Block)
    }

    @Test
    fun intentWithNonViewActionIsBlocked() {
        val evil = "intent://instagram.com/#Intent;action=android.intent.action.SEND;scheme=https;end"
        assertTrue(InstagramUrlPolicy.decide(evil, true) is UrlDecision.Block)
    }

    @Test
    fun intentWithoutHttpsAlternativeOpensAppWhenInstalled() {
        val deep = "intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=instagram;end"
        val d = InstagramUrlPolicy.decide(deep, true)
        assertTrue(d is UrlDecision.OpenExternal)
        assertEquals(InstagramUrlPolicy.INSTAGRAM_PACKAGE, (d as UrlDecision.OpenExternal).packageName)
    }

    @Test
    fun intentWithoutHttpsAlternativeBlockedWhenNotInstalled() {
        val deep = "intent://instagram.com/#Intent;action=android.intent.action.VIEW;scheme=instagram;end"
        assertTrue(InstagramUrlPolicy.decide(deep, false) is UrlDecision.Block)
    }

    @Test
    fun telAndMailtoUseSystemHandler() {
        assertTrue(InstagramUrlPolicy.decide("tel:+5511999999999", false) is UrlDecision.OpenSystemHandler)
        assertTrue(InstagramUrlPolicy.decide("mailto:a@b.com", false) is UrlDecision.OpenSystemHandler)
    }

    @Test
    fun emptyUrlIsBlocked() {
        assertTrue(InstagramUrlPolicy.decide("", false) is UrlDecision.Block)
        assertTrue(InstagramUrlPolicy.decide(null, false) is UrlDecision.Block)
    }
}
