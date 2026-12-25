package kz.ensignal.app

import android.app.Activity
import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.io.File

data class OptimizationResult(
    val cleanedBytes: Long,
    val stoppedCount: Int,
    val statusText: String
)

object QuickModeServiceHelper {

    /**
     * Запускает автоматическую оптимизацию без Root:
     * - очистка собственного кэша приложения;
     * - остановка фоновых процессов вне белого списка (killBackgroundProcesses);
     * - активация тихого режима звонков (CallScreeningService).
     */
    fun activateGameOptimization(
        context: Context,
        allowedPackages: Set<String>
    ): OptimizationResult {
        val cleaned = clearOwnCache(context)
        val stopped = stopBackgroundApps(context, allowedPackages)

        QuickModePrefs.setGameOptOn(context, true)
        QuickModePrefs.setLastCleanedMB(context, (cleaned / (1024.0 * 1024.0)).toFloat())
        QuickModePrefs.setLastStoppedCount(context, stopped)

        val log = "Щит активен · остановлено: $stopped · звонки: ${
            if (QuickModePrefs.isCallBlockEnabled(context)) "тихий режим" else "обычный"
        }"
        QuickModePrefs.setAutoLog(context, log)

        return OptimizationResult(
            cleanedBytes = cleaned,
            stoppedCount = stopped,
            statusText = log
        )
    }

    /**
     * Полностью возвращает обычный режим при выключении главного переключателя.
     */
    fun deactivateGameOptimization(context: Context) {
        QuickModePrefs.setGameOptOn(context, false)
        QuickModePrefs.setLastStoppedCount(context, 0)
        QuickModePrefs.setLastCleanedMB(context, 0f)
        QuickModePrefs.setAutoLog(context, "Обычный режим телефона")
    }

    private fun clearOwnCache(context: Context): Long {
        val dirs = listOfNotNull(context.cacheDir, context.externalCacheDir)
        var freed = 0L
        for (dir in dirs) {
            freed += deleteDirContents(dir)
        }
        return freed
    }

    private fun deleteDirContents(dir: File): Long {
        if (!dir.exists()) return 0L
        var bytes = 0L
        dir.listFiles()?.forEach { file ->
            bytes += if (file.isDirectory) {
                val sub = deleteDirContents(file)
                file.delete()
                sub
            } else {
                val len = file.length()
                if (file.delete()) len else 0L
            }
        }
        return bytes
    }

    private fun stopBackgroundApps(context: Context, allowedPackages: Set<String>): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        val pm = context.packageManager
        val selfPkg = context.packageName
        var count = 0

        val installed = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledApplications(0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        for (app in installed) {
            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (isSystem) continue
            val pkg = app.packageName
            if (pkg == selfPkg || pkg in allowedPackages) continue
            try {
                am.killBackgroundProcesses(pkg)
                count++
            } catch (_: Exception) {
                // Игнорируем системные ограничения
            }
        }
        return count
    }

    /**
     * Запрашивает роль фильтрации звонков (Android 10+).
     */
    fun hasCallScreeningRole(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val rm = context.getSystemService(RoleManager::class.java) ?: return false
        return rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
    }

    fun requestCallScreeningRole(activity: Activity, requestCode: Int = 4109) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val rm = activity.getSystemService(RoleManager::class.java) ?: return
        if (!rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
            val intent = rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
            try {
                @Suppress("DEPRECATION")
                activity.startActivityForResult(intent, requestCode)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Открывает инженерное меню радиомодуля (LTE Only) либо настройки мобильной сети.
     * Без Root Android не позволяет скрыто переключать режим сети.
     */
    fun openRadioInfoSettings(context: Context) {
        val candidates = listOf(
            ComponentName("com.android.phone", "com.android.phone.settings.RadioInfo"),
            ComponentName("com.android.settings", "com.android.settings.RadioInfo")
        )
        for (component in candidates) {
            try {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    this.component = component
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        try {
            val fallback = Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        } catch (_: Exception) {
            val wireless = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(wireless)
        }
    }
}
