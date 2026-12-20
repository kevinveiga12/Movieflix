package run.velixir.reelsai.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import run.velixir.reelsai.brain.NodeInfo
import run.velixir.reelsai.brain.ScreenSnapshot

/**
 * Servico de acessibilidade: le a arvore da tela e executa toques/texto.
 * Nao captura senhas, nao le tokens, nao contorna verificacoes.
 */
class ReelsAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // O cerebro consulta a tela sob demanda; nao precisamos reagir a cada evento.
    }

    override fun onInterrupt() {}

    /** Retrato atual da tela ativa. */
    fun snapshot(): ScreenSnapshot {
        val root = rootInActiveWindow ?: return ScreenSnapshot()
        val out = ArrayList<NodeInfo>()
        collect(root, out, 0)
        val dm = resources.displayMetrics
        return ScreenSnapshot(
            packageName = root.packageName?.toString() ?: "",
            nodes = out,
            width = dm.widthPixels,
            height = dm.heightPixels,
        )
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<NodeInfo>, depth: Int) {
        if (node == null || depth > 40 || out.size > 400) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString() ?: ""
        val desc = node.contentDescription?.toString() ?: ""
        val id = node.viewIdResourceName ?: ""
        if (text.isNotBlank() || desc.isNotBlank() || node.isClickable || node.isEditable) {
            out.add(
                NodeInfo(
                    text = text,
                    desc = desc,
                    viewId = id,
                    className = node.className?.toString() ?: "",
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    left = rect.left,
                    top = rect.top,
                    right = rect.right,
                    bottom = rect.bottom,
                ),
            )
        }
        for (i in 0 until node.childCount) {
            collect(node.getChild(i), out, depth + 1)
        }
    }

    /** Toca no centro do no (usa o proprio no, nao coordenada fixa). */
    fun tapNode(node: NodeInfo): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNode(root, node)
        if (target != null) {
            var cur: AccessibilityNodeInfo? = target
            while (cur != null) {
                if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                cur = cur.parent
            }
        }
        return tap(node.centerX.toFloat(), node.centerY.toFloat())
    }

    private fun findNode(root: AccessibilityNodeInfo, target: NodeInfo): AccessibilityNodeInfo? {
        val rect = Rect()
        root.getBoundsInScreen(rect)
        val text = root.text?.toString() ?: ""
        val desc = root.contentDescription?.toString() ?: ""
        if ((text == target.text && desc == target.desc) &&
            rect.left == target.left && rect.top == target.top
        ) return root
        for (i in 0 until root.childCount) {
            findNode(root.getChild(i) ?: continue, target)?.let { return it }
        }
        return null
    }

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Escreve texto num campo editavel. */
    fun typeText(node: NodeInfo, text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNode(root, node) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        // Fallback: foca o campo e usa ACTION_PASTE via clipboard
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return false
    }

    companion object {
        @Volatile
        var instance: ReelsAccessibilityService? = null
    }
}
