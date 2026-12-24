package kz.ensignal.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Весь трафик, кроме выбранных игр, уходит в локальный туннель,
 * который никто не читает: пакеты просто пропадают. Сервера нет.
 */
class ShieldVpnService : VpnService() {
    private var tun: ParcelFileDescriptor? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { shutdown(); return START_NOT_STICKY }
        showNotification()
        val games = allowed(this)
        if (games.isEmpty()) { shutdown(); return START_NOT_STICKY }

        val builder = Builder()
            .setSession("ENsignal")
            .addAddress("10.111.0.2", 32)
            .addAddress("fd00:111::2", 128)
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)

        val passed = games.count { runCatching { builder.addDisallowedApplication(it) }.isSuccess }
        if (passed == 0) { shutdown(); return START_NOT_STICKY }
        // Само приложение тоже вне туннеля, чтобы работал пинг
        runCatching { builder.addDisallowedApplication(packageName) }

        // Сначала новый туннель, потом закрываем старый: без «дыры»
        val next = runCatching { builder.establish() }.getOrNull()
        if (next == null) { shutdown(); return START_NOT_STICKY }
        tun?.close()
        tun = next
        running = true
        return START_STICKY
    }

    private fun showNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Игровой щит", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Игровой щит включён")
            .setContentText("Интернет только для выбранных игр")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        else startForeground(1, n)
    }

    private fun shutdown() {
        tun?.close(); tun = null
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() = shutdown()
    override fun onDestroy() { tun?.close(); tun = null; running = false; super.onDestroy() }

    companion object {
        private const val CHANNEL = "shield"
        const val ACTION_STOP = "kz.ensignal.STOP"
        var running by mutableStateOf(false)
            private set

        private fun prefs(c: Context) = c.getSharedPreferences("shield", Context.MODE_PRIVATE)
        fun allowed(c: Context): Set<String> =
            prefs(c).getStringSet("allowed", emptySet())!!.toSet()
        fun save(c: Context, set: Set<String>) =
            prefs(c).edit().putStringSet("allowed", set).apply()

        fun start(c: Context) { c.startForegroundService(Intent(c, ShieldVpnService::class.java)) }
        fun stop(c: Context) { c.startService(Intent(c, ShieldVpnService::class.java).setAction(ACTION_STOP)) }
    }
}
