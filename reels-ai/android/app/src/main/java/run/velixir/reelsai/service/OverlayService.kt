package run.velixir.reelsai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import run.velixir.reelsai.MainActivity
import run.velixir.reelsai.R

/**
 * Menu flutuante sobre outros aplicativos.
 *
 *  - Bolinha pequena com icone de IA (gradiente roxo/vermelho), arrastavel.
 *  - Painel compacto: Postar Reels em Massa, Iniciar, Pausar, Retomar,
 *    Fila, Historico, Minimizar, Esconder.
 *  - Minimizar: recolhe o painel e mantem a bolinha.
 *  - Esconder: remove a interface flutuante, mantem o servico e a automacao
 *    ativos, com notificacao persistente para reabrir o menu.
 */
class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private var bubble: View? = null
    private var statusView: TextView? = null
    private var expanded = false
    private var hidden = false
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, 700)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createChannel()
        startForeground(NOTIF_ID, buildNotification())
        showBubble()
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> showAgain()
            ACTION_HIDE -> hideOverlay()
        }
        return START_STICKY
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Icone da bolinha: circulo com gradiente roxo/vermelho e simbolo de IA. */
    private inner class AiBubbleView(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val r = minOf(w, h) / 2f
            val rect = RectF(0f, 0f, w, h)
            paint.shader = android.graphics.LinearGradient(
                0f, 0f, w, h,
                intArrayOf(Color.parseColor("#7C3AED"), Color.parseColor("#E50914")),
                null, android.graphics.Shader.TileMode.CLAMP,
            )
            canvas.drawRoundRect(rect, r, r, paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            paint.color = Color.parseColor("#FFFFFF")
            paint.alpha = 60
            canvas.drawRoundRect(rect, r, r, paint)
            paint.style = Paint.Style.FILL
            paint.alpha = 255
            // Simbolo: estrela de 4 pontas (assistente de IA)
            val cx = w / 2f; val cy = h / 2f; val s = r * 0.55f
            val path = android.graphics.Path().apply {
                moveTo(cx, cy - s)
                quadraticTo(cx + s * 0.18f, cy - s * 0.18f, cx + s, cy)
                quadraticTo(cx + s * 0.18f, cy + s * 0.18f, cx, cy + s)
                quadraticTo(cx - s * 0.18f, cy + s * 0.18f, cx - s, cy)
                quadraticTo(cx - s * 0.18f, cy - s * 0.18f, cx, cy - s)
                close()
            }
            paint.color = Color.WHITE
            canvas.drawPath(path, paint)
            // Ponto de estado (verde/amarelo/cinza)
            val running = AutomationState.running.value
            val paused = AutomationState.paused.value
            paint.color = when {
                !running -> Color.parseColor("#9A93AD")
                paused -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#22C55E")
            }
            canvas.drawCircle(w - dp(7), dp(7), dp(4).toFloat(), paint)
        }
    }

    private fun showBubble() {
        val b = AiBubbleView(this)
        bubble = b
        val lp = WindowManager.LayoutParams(
            dp(48), dp(48),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(10)
            y = dp(240)
        }
        params = lp
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        b.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX; downY = ev.rawY; startX = lp.x; startY = lp.y; moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (kotlin.math.abs(dx) > dp(6) || kotlin.math.abs(dy) > dp(6)) moved = true
                    lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                    root?.let { wm.updateViewLayout(it, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) toggleMenu()
                    true
                }
                else -> false
            }
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(b)
        }
        wm.addView(root, lp)
        hidden = false
    }

    private fun toggleMenu() {
        val container = root ?: return
        val lp = params ?: return
        if (expanded) {
            container.removeAllViews()
            bubble?.let { container.addView(it) }
            lp.width = dp(48); lp.height = dp(48)
            expanded = false
        } else {
            container.removeAllViews()
            container.addView(buildPanel())
            lp.width = WindowManager.LayoutParams.WRAP_CONTENT
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT
            expanded = true
            refreshStatus()
        }
        wm.updateViewLayout(container, lp)
    }

    private fun buildPanel(): LinearLayout {
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#F20A0710"))
                setStroke(dp(1), Color.parseColor("#7C3AED"))
            }
            elevation = dp(10).toFloat()
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = AiBubbleView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
        }
        header.addView(dot)
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }
        titleCol.addView(TextView(this).apply {
            text = "Reels IA"; textSize = 13f; setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        statusView = TextView(this).apply {
            text = "Parado"; textSize = 10f; setTextColor(Color.parseColor("#9A93AD"))
        }
        titleCol.addView(statusView)
        header.addView(titleCol)
        p.addView(header)

        p.addView(menuButton("Postar Reels em Massa", accent = true) {
            toggleMenu()
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("open_picker", true)
            })
        })
        p.addView(menuButton("Iniciar") { AutomationService.send(this, AutomationService.ACTION_START) })
        p.addView(menuButton("Pausar") { AutomationService.send(this, AutomationService.ACTION_PAUSE) })
        p.addView(menuButton("Retomar") { AutomationService.send(this, AutomationService.ACTION_RESUME) })
        p.addView(menuButton("Fila") {
            toggleMenu()
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("open_queue", true)
            })
        })
        p.addView(menuButton("Historico") {
            toggleMenu()
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("open_history", true)
            })
        })
        p.addView(menuButton("Minimizar") { toggleMenu() })
        p.addView(menuButton("Esconder") { hideOverlay() })
        return p
    }

    private fun hideOverlay() {
        val container = root ?: return
        runCatching { wm.removeView(container) }
        root = null
        expanded = false
        hidden = true
        updateNotification("Menu escondido \u2014 automacao ativa. Toque para reabrir.")
    }

    private fun showAgain() {
        if (root == null) {
            showBubble()
        } else if (hidden) {
            hidden = false
        }
        updateNotification("Menu flutuante ativo")
    }

    private fun refreshStatus() {
        val v = statusView ?: return
        val running = AutomationState.running.value
        val paused = AutomationState.paused.value
        v.text = when {
            !running -> "Parado"
            paused -> "Pausado"
            else -> "Executando"
        }
        v.setTextColor(
            when {
                !running -> Color.parseColor("#9A93AD")
                paused -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#22C55E")
            },
        )
        bubble?.invalidate()
    }

    private fun menuButton(label: String, accent: Boolean = false, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (accent) Color.parseColor("#3B1D6E") else Color.parseColor("#1A1226"))
                setStroke(dp(1), if (accent) Color.parseColor("#E50914") else Color.parseColor("#7C3AED"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(5) }
            setOnClickListener { onClick() }
        }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Reels IA \u2014 menu flutuante", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String = "Menu flutuante ativo"): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val showIntent = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayService::class.java).setAction(ACTION_SHOW),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Reels IA")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .addAction(0, "Reabrir menu", showIntent)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "reels_ai_overlay"
        const val NOTIF_ID = 4202
        const val ACTION_SHOW = "run.velixir.reelsai.OVERLAY_SHOW"
        const val ACTION_HIDE = "run.velixir.reelsai.OVERLAY_HIDE"
    }
}
