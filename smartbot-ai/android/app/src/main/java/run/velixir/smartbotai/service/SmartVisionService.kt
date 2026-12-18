package run.velixir.smartbotai.service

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
import run.velixir.smartbotai.engine.ScreenDetector
import run.velixir.smartbotai.engine.ScreenKind
import run.velixir.smartbotai.engine.UiElement

/**
 * ── SMART VISION SERVICE ─────────────────────────────────────────────────────
 *
 * AccessibilityService próprio, ativado voluntariamente pelo usuário.
 * Lê apenas os textos e elementos VISÍVEIS da tela do Instagram oficial e
 * executa toques/digitação em elementos acessíveis. Nunca lê senha, cookies,
 * tokens ou sessão interna do Instagram.
 */
class SmartVisionService : AccessibilityService() {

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
        VisionBridge.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg != VisionBridge.INSTAGRAM_PACKAGE) return
        VisionBridge.onEventReceived()
        val root = rootInActiveWindow
        if (root == null) {
            VisionBridge.onEventError("Janela do Instagram não acessível no momento.")
            return
        }
        val elements = VisionBridge.collectElements(root)
        VisionBridge.onScreen(elements)
    }

    override fun onInterrupt() {
        VisionBridge.setLastAction("Serviço interrompido temporariamente pelo sistema")
    }

    override fun onDestroy() {
        VisionBridge.detach()
        super.onDestroy()
    }
}

object VisionBridge {

    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    private var service: SmartVisionService? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _screen = MutableStateFlow(ScreenKind.UNKNOWN)
    val screen: StateFlow<ScreenKind> = _screen.asStateFlow()

    private val _elements = MutableStateFlow<List<UiElement>>(emptyList())
    val elements: StateFlow<List<UiElement>> = _elements.asStateFlow()

    private val _lastAction = MutableStateFlow("")
    val lastAction: StateFlow<String> = _lastAction.asStateFlow()

    private val _eventCount = MutableStateFlow(0)
    val eventCount: StateFlow<Int> = _eventCount.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun attach(s: SmartVisionService) {
        service = s
        _connected.value = true
        _lastError.value = null
    }

    fun detach() {
        service = null
        _connected.value = false
        _screen.value = ScreenKind.UNKNOWN
        _elements.value = emptyList()
    }

    fun onEventReceived() { _eventCount.value = _eventCount.value + 1 }
    fun onEventError(message: String) { _lastError.value = message }
    fun setLastAction(text: String) { _lastAction.value = text }

    fun onScreen(elements: List<UiElement>) {
        _elements.value = elements
        _screen.value = ScreenDetector.detect(elements.map { it.label })
    }

    fun isConnected(): Boolean = service != null

    fun isEnabledInSettings(context: Context): Boolean {
        val expected = ComponentName(context, SmartVisionService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any {
            it.equals(expected.flattenToString(), ignoreCase = true) ||
                it.equals(expected.flattenToShortString(), ignoreCase = true)
        }
    }

    fun isInstagramInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(INSTAGRAM_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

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

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(intent) } catch (_: Exception) {}
    }

    fun collectElements(root: AccessibilityNodeInfo, limit: Int = 160): List<UiElement> {
        val out = ArrayList<UiElement>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 500 && out.size < limit) {
            val node = queue.removeFirst()
            visited++
            val t = node.text?.toString()?.trim().orEmpty()
            val d = node.contentDescription?.toString()?.trim().orEmpty()
            val label = when {
                t.isNotEmpty() && d.isNotEmpty() && d != t -> "$t $d"
                t.isNotEmpty() -> t
                else -> d
            }
            val cls = node.className?.toString().orEmpty()
            val editable = node.isEditable || cls.contains("EditText")
            if (label.isNotEmpty() || editable) {
                out.add(UiElement(label, node.isClickable, editable, node.isEnabled))
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return out
    }

    private fun root(): AccessibilityNodeInfo? = service?.rootInActiveWindow

    fun findClickable(terms: List<String>): AccessibilityNodeInfo? {
        val r = root() ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(r)
        var visited = 0
        while (queue.isNotEmpty() && visited < 500) {
            val node = queue.removeFirst()
            visited++
            val label = (node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty()).trim()
            if (label.isNotEmpty() && run.velixir.smartbotai.engine.VisionText.containsAny(label, terms)) {
                var cur: AccessibilityNodeInfo? = node
                var depth = 0
                while (cur != null && depth < 6) {
                    if (cur.isClickable && cur.isEnabled) return cur
                    cur = cur.parent
                    depth++
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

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
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return null
    }

    fun click(node: AccessibilityNodeInfo): Boolean =
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)

    fun setText(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun pressBack(): Boolean =
        service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) ?: false
}
