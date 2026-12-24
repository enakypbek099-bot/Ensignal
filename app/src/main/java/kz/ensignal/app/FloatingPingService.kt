package kz.ensignal.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class FloatingPingService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var cm: ConnectivityManager
    private var rootView: LinearLayout? = null
    private var iconView: SignalIconView? = null
    private var textView: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var executor: ScheduledExecutorService? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isWifi = false

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            updateNetworkType(caps)
        }

        override fun onAvailable(network: Network) {
            updateNetworkType(cm.getNetworkCapabilities(network))
        }

        override fun onLost(network: Network) {
            updateNetworkType(cm.getNetworkCapabilities(cm.activeNetwork))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        cm = getSystemService(ConnectivityManager::class.java)
        updateNetworkType(cm.getNetworkCapabilities(cm.activeNetwork))
        runCatching { cm.registerDefaultNetworkCallback(netCallback) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        startForegroundNotification()
        if (rootView == null) createOverlay()
        startPingLoop()
        running = true
        return START_STICKY
    }

    private fun startForegroundNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Мини-пинг", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("ENsignal · Мини-пинг")
            .setContentText("Отображается поверх других приложений")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun dp(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics
    ).toInt()

    private fun createOverlay() {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(999f).toFloat()
            setColor(Color.parseColor("#E60A0C10"))
            setStroke(dp(1f), Color.parseColor("#29FFFFFF"))
        }

        val sigView = SignalIconView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(16f), dp(13f)).apply {
                marginEnd = dp(6f)
            }
        }
        val tv = TextView(this).apply {
            text = "— мс"
            setTextColor(Color.parseColor("#F3F5F8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            fontFeatureSettings = "tnum"
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            elevation = dp(6f).toFloat()
            addView(sigView)
            addView(tv)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - dp(100f)
            y = dp(90f)
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        container.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = e.rawX
                    touchY = e.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxX = (resources.displayMetrics.widthPixels - container.width).coerceAtLeast(0)
                    val maxY = (resources.displayMetrics.heightPixels - container.height).coerceAtLeast(0)
                    params.x = (startX + (e.rawX - touchX)).toInt().coerceIn(0, maxX)
                    params.y = (startY + (e.rawY - touchY)).toInt().coerceIn(0, maxY)
                    runCatching { wm.updateViewLayout(container, params) }
                    true
                }
                else -> false
            }
        }

        rootView = container
        iconView = sigView
        textView = tv
        lp = params
        runCatching { wm.addView(container, params) }
    }

    private fun updateNetworkType(caps: NetworkCapabilities?) {
        val wifiNow = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        if (wifiNow != isWifi) {
            isWifi = wifiNow
            mainHandler.post { iconView?.setState(isWifi, lastPingMs) }
        }
    }

    private fun startPingLoop() {
        if (executor != null) return
        executor = Executors.newSingleThreadScheduledExecutor().also { exec ->
            exec.scheduleWithFixedDelay({
                val ms = measureTcpPing()
                lastPingMs = ms
                mainHandler.post {
                    textView?.text = if (ms != null) "$ms мс" else "— мс"
                    iconView?.setState(isWifi, ms)
                }
            }, 0, 1500, TimeUnit.MILLISECONDS)
        }
    }

    private fun measureTcpPing(): Int? {
        val targets = listOf("1.1.1.1", "8.8.8.8")
        for (host in targets) {
            try {
                Socket().use { socket ->
                    val start = SystemClock.elapsedRealtime()
                    socket.connect(InetSocketAddress(host, 53), 1200)
                    return (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun shutdown() {
        executor?.shutdownNow()
        executor = null
        runCatching { cm.unregisterNetworkCallback(netCallback) }
        rootView?.let { runCatching { wm.removeView(it) } }
        rootView = null
        iconView = null
        textView = null
        lastPingMs = null
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private class SignalIconView(context: Context) : View(context) {
        private var wifi = false
        private var ms: Int? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arcRect = RectF()

        fun setState(isWifi: Boolean, pingMs: Int?) {
            wifi = isWifi
            ms = pingMs
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val p = ms ?: 999
            val activeCount = when {
                ms == null -> 0
                p <= 25 -> 4
                p <= 45 -> 3
                p <= 80 -> 2
                else -> 1
            }
            val activeCol = when (activeCount) {
                4 -> Color.parseColor("#2EA46E")
                3 -> Color.parseColor("#D6A43E")
                2 -> Color.parseColor("#D96E2C")
                1 -> Color.parseColor("#C94242")
                else -> Color.parseColor("#2EFFFFFF")
            }
            val offCol = Color.parseColor("#2EFFFFFF")

            if (wifi) {
                paint.style = Paint.Style.FILL
                paint.color = if (activeCount >= 1) activeCol else offCol
                canvas.drawCircle(w / 2f, h - h * 0.14f, h * 0.1f, paint)

                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = w * 0.11f
                val radii = floatArrayOf(h * 0.30f, h * 0.56f, h * 0.82f)
                for (i in radii.indices) {
                    val r = radii[i]
                    val cy = h - h * 0.14f
                    arcRect.set(w / 2f - r, cy - r, w / 2f + r, cy + r)
                    paint.color = if (activeCount >= i + 2) activeCol else offCol
                    canvas.drawArc(arcRect, 225f, 90f, false, paint)
                }
            } else {
                paint.style = Paint.Style.FILL
                val barW = w / 6f
                val gap = barW * 0.65f
                val startX = (w - (barW * 4f + gap * 3f)) / 2f
                val heights = floatArrayOf(0.32f, 0.54f, 0.76f, 1.0f)
                for (i in 0..3) {
                    val bh = h * heights[i]
                    val x = startX + i * (barW + gap)
                    paint.color = if (i < activeCount) activeCol else offCol
                    canvas.drawRoundRect(x, h - bh, x + barW, h, barW / 2f, barW / 2f, paint)
                }
            }
        }
    }

    companion object {
        private const val CHANNEL = "floating_ping"
        private const val NOTIF_ID = 2
        const val ACTION_STOP = "kz.ensignal.PING_STOP"

        var running by mutableStateOf(false)
            private set
        var lastPingMs by mutableStateOf<Int?>(null)
            private set

        fun start(c: Context) {
            c.startForegroundService(Intent(c, FloatingPingService::class.java))
        }

        fun stop(c: Context) {
            c.startService(Intent(c, FloatingPingService::class.java).setAction(ACTION_STOP))
        }
    }
}
