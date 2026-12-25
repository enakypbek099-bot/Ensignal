package kz.ensignal.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.TrafficStats
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

class StatusBarSpeedService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var nm: NotificationManager
    private lateinit var openIntent: PendingIntent

    private var prevRx = 0L
    private var prevTx = 0L
    private var prevTime = 0L
    private var lastIconKey = ""
    private var cachedIcon: Icon? = null

    private val iconBmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    private val iconCanvas = Canvas(iconBmp)
    private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        textSize = 26f
    }

    private val tick = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            val valid = rx != TrafficStats.UNSUPPORTED.toLong() && tx != TrafficStats.UNSUPPORTED.toLong()

            if (valid && prevTime > 0L) {
                val dtSec = ((now - prevTime).coerceAtLeast(200L)) / 1000.0
                val rxBps = ((rx - prevRx).coerceAtLeast(0L)) / dtSec
                val txBps = ((tx - prevTx).coerceAtLeast(0L)) / dtSec
                val totalBps = rxBps + txBps
                updateNotification(totalBps, rxBps, txBps)
            }

            if (valid) {
                prevRx = rx
                prevTx = tx
            }
            prevTime = now
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)

        // Удаляем старые каналы, чтобы One UI не кэшировал IMPORTANCE_LOW
        nm.deleteNotificationChannel("status_speed")
        nm.deleteNotificationChannel("status_speed_v2")

        // IMPORTANCE_DEFAULT без звука и вибрации позволяет показывать иконку в статус-баре
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                "Скорость в строке состояния",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Постоянный индикатор скорости интернета рядом с часами"
                setSound(null, null)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )

        openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        prevRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        prevTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        prevTime = SystemClock.elapsedRealtime()
        lastIconKey = ""
        cachedIcon = null

        val first = buildNotification("0", "KB", "↓ 0 KB/s · ↑ 0 KB/s")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, first)
        }

        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000L)
        running = true
        return START_STICKY
    }

    private fun formatIcon(bps: Double): Pair<String, String> = when {
        bps >= 1024.0 * 1024.0 -> {
            val mb = bps / (1024.0 * 1024.0)
            val txt = if (mb >= 10.0) "${mb.toInt()}" else String.format(Locale.US, "%.1f", mb)
            txt to "MB"
        }
        bps >= 1024.0 -> {
            val kb = (bps / 1024.0).toInt().coerceAtLeast(1)
            "$kb" to "KB"
        }
        bps >= 1.0 -> "${bps.toInt()}" to "B"
        else -> "0" to "KB"
    }

    private fun formatLine(bps: Double): String = when {
        bps >= 1024.0 * 1024.0 -> String.format(Locale.US, "%.2f MB/s", bps / (1024.0 * 1024.0))
        bps >= 1024.0 -> "${(bps / 1024.0).toInt()} KB/s"
        else -> "${bps.toInt()} B/s"
    }

    private fun updateNotification(totalBps: Double, rxBps: Double, txBps: Double) {
        val (num, unit) = formatIcon(totalBps)
        val sub = "↓ ${formatLine(rxBps)} · ↑ ${formatLine(txBps)}"
        nm.notify(NOTIF_ID, buildNotification(num, unit, sub))
    }

    private fun buildNotification(num: String, unit: String, sub: String): Notification {
        val key = "$num|$unit"
        val icon = if (key == lastIconKey && cachedIcon != null) {
            cachedIcon!!
        } else {
            lastIconKey = key
            iconBmp.eraseColor(Color.TRANSPARENT)
            numPaint.textSize = when (num.length) {
                1 -> 58f
                2 -> 52f
                3 -> 42f
                else -> 36f
            }
            iconCanvas.drawText(num, 48f, 54f, numPaint)
            iconCanvas.drawText(unit, 48f, 88f, unitPaint)
            Icon.createWithBitmap(iconBmp.copy(Bitmap.Config.ARGB_8888, false)).also {
                cachedIcon = it
            }
        }

        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(icon)
            .setContentTitle("$num $unit/s")
            .setContentText(sub)
            .setContentIntent(openIntent)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun shutdown() {
        handler.removeCallbacks(tick)
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "status_speed_v3"
        private const val NOTIF_ID = 3
        const val ACTION_STOP = "kz.ensignal.SPEED_STOP"

        var running by mutableStateOf(false)
            private set

        fun start(c: Context) {
            c.startForegroundService(Intent(c, StatusBarSpeedService::class.java))
        }

        fun stop(c: Context) {
            c.startService(Intent(c, StatusBarSpeedService::class.java).setAction(ACTION_STOP))
        }
    }
}
