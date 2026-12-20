package run.velixir.reelsai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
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
 * Menu flutuante sobre outros aplicativos: bolinha discreta e arrastavel
 * que expande num painel compacto com os controles da automacao.
 */
class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private var bubble: TextView? = null
    private var panel: LinearLayout? = null
    private var statusView: TextView? = null
    private var expanded = false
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun bubbleDrawable(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#7C3AED"))
        setStroke(dp(2), Color.parseColor("#E50914"))
    }

    private fun showBubble() {
        val b = TextView(this).apply {
            text = "IA"
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = bubbleDrawable()
            elevation = dp(6).toFloat()
        }
        bubble = b
        val lp = WindowManager.LayoutParams(
            dp(46), dp(46),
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
                    wm.updateViewLayout(root, lp)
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
    }

    private fun toggleMenu() {
        val container = root ?: return
        val lp = params ?: return
        if (expanded) {
            container.removeAllViews()
            bubble?.let { container.addView(it) }
            lp.width = dp(46); lp.height = dp(46)
            expanded = false
        } else {
            container.removeAllViews()
            val p = buildPanel()
            panel = p
            container.addView(p)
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
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#F20A0710"))
                setStroke(dp(1), Color.parseColor("#7C3AED"))
            }
            elevation = dp(10).toFloat()
        }
        // Cabecalho: bolinha + titulo + estado
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = TextView(this).apply {
            text = "IA"; textSize = 11f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = bubbleDrawable()
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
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

        p.addView(menuButton("Postar Reels em massa", accent = true) {
            toggleMenu()
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("open_picker", true)
            })
        })
        p.addView(menuButton("Iniciar") { AutomationService.send(this, AutomationService.ACTION_START) })
        p.addView(menuButton("Pausar") { AutomationService.send(this, AutomationService.ACTION_PAUSE) })
        p.addView(menuButton("Retomar") { AutomationService.send(this, AutomationService.ACTION_RESUME) })
        p.addView(menuButton("Parar") { AutomationService.send(this, AutomationService.ACTION_STOP) })
        p.addView(menuButton("Fila") {
            toggleMenu()
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("open_queue", true)
            })
        })
        p.addView(menuButton("Recolher") { toggleMenu() })
        return p
    }

    private fun refreshStatus() {
        val v = statusView ?: return
        val running = AutomationState.running.value
        val paused = AutomationState.paused.value
        val text = when {
            !running -> "Parado"
            paused -> "Pausado"
            else -> "Executando"
        }
        v.text = text
        v.setTextColor(
            when {
                !running -> Color.parseColor("#9A93AD")
                paused -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#22C55E")
            },
        )
    }

    private fun menuButton(label: String, accent: Boolean = false, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(8), dp(12), dp(8))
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
            val ch = NotificationChannel(CHANNEL_ID, "Reels IA — menu flutuante", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Reels IA")
            .setContentText("Menu flutuante ativo")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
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
    }
}
