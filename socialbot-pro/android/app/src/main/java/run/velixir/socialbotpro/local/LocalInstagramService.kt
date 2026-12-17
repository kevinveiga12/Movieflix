package run.velixir.socialbotpro.local

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ── SERVIÇO DE ACESSIBILIDADE PRÓPRIO DO INSTAGRAM LOCAL ────────────────────
 *
 * Ativado VOLUNTARIAMENTE pelo usuário em Configurações → Acessibilidade.
 *
 * O que ele faz:
 *  - lê apenas os textos VISÍVEIS da tela do Instagram;
 *  - identifica a tela atual (início, busca, perfil, conversa…);
 *  - executa toques e digitação em elementos visíveis e acessíveis.
 *
 * O que ele NUNCA faz:
 *  - pedir, capturar ou armazenar a senha do Instagram;
 *  - ler cookies, tokens, bancos de dados ou sessão interna do Instagram;
 *  - agir em qualquer app que não seja o Instagram oficial;
 *  - executar em segundo plano quando o Android não permite.
 */
class LocalInstagramService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        info.flags = info.flags or
            AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        info.notificationTimeout = 120L
        serviceInfo = info
        LocalBridge.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg != LocalBridge.INSTAGRAM_PACKAGE) return
        LocalBridge.onEventReceived()
        val root = rootInActiveWindow
        if (root == null) {
            LocalBridge.onEventError("Evento recebido, mas rootInActiveWindow veio nulo (janela do Instagram não acessível).")
            return
        }
        val texts = LocalBridge.collectTexts(root)
        LocalBridge.onScreenTexts(texts)
    }

    override fun onInterrupt() {
        // Interrupção momentânea do sistema: mantém o serviço conectado.
        LocalBridge.setLastAction("Serviço interrompido temporariamente pelo sistema")
    }

    override fun onDestroy() {
        LocalBridge.detach()
        super.onDestroy()
    }
}

/**
 * Ponte entre o serviço de acessibilidade e o restante do app.
 *
 * Guarda apenas o estado da TELA ATUAL (textos visíveis) e a referência ao
 * serviço. Nada de credenciais, cookies ou dados internos do Instagram.
 */
object LocalBridge {

    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    private var service: LocalInstagramService? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _screen = MutableStateFlow(LocalScreen.DESCONHECIDA)
    val screen: StateFlow<LocalScreen> = _screen.asStateFlow()

    private val _visibleTexts = MutableStateFlow<List<String>>(emptyList())
    val visibleTexts: StateFlow<List<String>> = _visibleTexts.asStateFlow()

    private val _lastAction = MutableStateFlow("")
    val lastAction: StateFlow<String> = _lastAction.asStateFlow()

    // ── Diagnóstico (2.1.1): evidência de que o serviço recebe eventos ──
    private val _eventCount = MutableStateFlow(0)
    val eventCount: StateFlow<Int> = _eventCount.asStateFlow()

    private val _lastEventAt = MutableStateFlow(0L)
    val lastEventAt: StateFlow<Long> = _lastEventAt.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun attach(s: LocalInstagramService) {
        service = s
        _connected.value = true
        _lastError.value = null
    }

    fun detach() {
        service = null
        _connected.value = false
        _screen.value = LocalScreen.DESCONHECIDA
        _visibleTexts.value = emptyList()
    }

    fun onEventReceived() {
        _eventCount.value = _eventCount.value + 1
        _lastEventAt.value = System.currentTimeMillis()
    }

    fun onEventError(message: String) {
        _lastError.value = message
    }

    fun onScreenTexts(texts: List<String>) {
        _visibleTexts.value = texts
        _screen.value = LocalScreenDetector.detect(texts)
    }

    fun setLastAction(text: String) {
        _lastAction.value = text
    }

    /** O serviço está ativo e conectado? */
    fun isConnected(): Boolean = service != null

    /** O usuário ativou o serviço nas configurações do Android? */
    fun isEnabledInSettings(context: Context): Boolean {
        val expected = ComponentName(context, LocalInstagramService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any {
            it.equals(expected.flattenToString(), ignoreCase = true) ||
                it.equals(expected.flattenToShortString(), ignoreCase = true)
        }
    }

    /** O app oficial do Instagram está instalado? */
    fun isInstagramInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(INSTAGRAM_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * Abre o Instagram pelo mecanismo oficial de inicialização de aplicativos
     * (Intent de launch do pacote). Não usa deep links privados nem adb.
     */
    fun openInstagram(context: Context): Boolean {
        val intent: Intent = context.packageManager.getLaunchIntentForPackage(INSTAGRAM_PACKAGE)
            ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Abre as configurações do app (para "configurações restritas" no Samsung). */
    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = android.net.Uri.fromParts("package", context.packageName, null)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(intent) } catch (_: Exception) {}
    }

    /** Abre a tela de acessibilidade do Android para o usuário ativar o serviço. */
    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            // sem tela de acessibilidade: o usuário ativa manualmente
        }
    }

    // ── Leitura da árvore de acessibilidade ────────────────────────────────

    fun collectTexts(root: AccessibilityNodeInfo, limit: Int = 120): List<String> {
        val out = ArrayList<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 400 && out.size < limit) {
            val node = queue.removeFirst()
            visited++
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) out.add(t)
            if (d.isNotEmpty() && d != t) out.add(d)
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                queue.add(child)
            }
        }
        return out
    }

    private fun root(): AccessibilityNodeInfo? = service?.rootInActiveWindow

    /**
     * Procura um nó visível cujo texto/descrição contenha um dos termos e
     * devolve o nó clicável (o próprio ou um ancestral clicável).
     */
    fun findClickable(terms: List<String>): AccessibilityNodeInfo? {
        val r = root() ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(r)
        var visited = 0
        while (queue.isNotEmpty() && visited < 500) {
            val node = queue.removeFirst()
            visited++
            val label = (node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty()).trim()
            if (label.isNotEmpty() && LocalText.containsAny(label, terms)) {
                var cur: AccessibilityNodeInfo? = node
                var depth = 0
                while (cur != null && depth < 6) {
                    if (cur.isClickable && cur.isEnabled) return cur
                    cur = cur.parent
                    depth++
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    /** Procura um campo de texto editável visível. */
    fun findEditable(): AccessibilityNodeInfo? {
        val r = root() ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(r)
        var visited = 0
        while (queue.isNotEmpty() && visited < 500) {
            val node = queue.removeFirst()
            visited++
            val cls = node.className?.toString().orEmpty()
            if (node.isEditable || cls.contains("EditText")) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    fun click(node: AccessibilityNodeInfo): Boolean =
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)

    /** Preenche um campo de texto visível (sem tocar em nada fora da tela). */
    fun setText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun pressBack(): Boolean =
        service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) ?: false
}
