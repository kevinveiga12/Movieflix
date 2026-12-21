package run.velixir.reelsai.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import run.velixir.reelsai.brain.NodeInfo
import run.velixir.reelsai.brain.ScreenSnapshot
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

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

    /** Volta uma tela (botao Voltar do Android). */
    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    /** Desliza o dedo de (x1,y1) ate (x2,y2) — usado para rolar a grade de videos. */
    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 350))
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

    /**
     * Captura a tela atual (Android 11+) e devolve JPEG em base64, reduzido
     * para caber no payload de visao. Retorna null se indisponivel.
     */
    suspend fun captureScreenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return try {
            suspendCancellableCoroutine { cont ->
                takeScreenshot(
                    android.view.Display.DEFAULT_DISPLAY,
                    java.util.concurrent.Executors.newSingleThreadExecutor(),
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            try {
                                val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                val bmp = hw?.copy(Bitmap.Config.ARGB_8888, false)
                                result.hardwareBuffer.close()
                                if (bmp == null) { cont.resume(null); return }
                                val scale = 720f / bmp.width.coerceAtLeast(1)
                                val small = if (scale < 1f) Bitmap.createScaledBitmap(
                                    bmp, 720, (bmp.height * scale).toInt().coerceAtLeast(1), true,
                                ) else bmp
                                val out = ByteArrayOutputStream()
                                small.compress(Bitmap.CompressFormat.JPEG, 60, out)
                                cont.resume(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
                            } catch (_: Exception) {
                                cont.resume(null)
                            }
                        }
                        override fun onFailure(errorCode: Int) { cont.resume(null) }
                    },
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        @Volatile
        var instance: ReelsAccessibilityService? = null
    }
}
