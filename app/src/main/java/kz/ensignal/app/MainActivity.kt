package kz.ensignal.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Accent = Color(0xFF2EA46E)
private val TextMain = Color(0xFFF3F5F8)
private val Muted = Color(0xFF788294)

class MainActivity : ComponentActivity() {
    private var resumed by mutableIntStateOf(0)

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) ShieldVpnService.start(this)
    }
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { resumed++ }

    override fun onResume() { super.onResume(); resumed++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent)) { Screen() } }
    }

    private fun toggle(on: Boolean) {
        if (!on) return ShieldVpnService.stop(this)
        val ask = VpnService.prepare(this)
        if (ask != null) vpnConsent.launch(ask) else ShieldVpnService.start(this)
    }

    private fun open(action: String) = startActivity(Intent(action, Uri.parse("package:$packageName")))

    private fun games(): List<Pair<String, String>> {
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(main, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }

    @Composable
    private fun Screen() {
        var selected by remember { mutableStateOf(ShieldVpnService.allowed(this)) }
        val apps = remember(resumed) { games() }
        val battery = remember(resumed) {
            getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        }
        val overlay = remember(resumed) { Settings.canDrawOverlays(this) }
        val notify = remember(resumed) {
            Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        }

        LazyColumn(
            Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(horizontal = 13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text("ENsignal", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(vertical = 10.dp))
            }
            item {
                Card3D {
                    Column(Modifier.weight(1f)) {
                        Text("Игровой щит (Белый список)", color = TextMain, fontWeight = FontWeight.Bold)
                        Text("Выбрано: ${selected.size}", color = Muted, fontSize = 12.sp)
                    }
                    Switch(ShieldVpnService.running, ::toggle,
                        enabled = ShieldVpnService.running || selected.isNotEmpty())
                }
            }
            item {
                Permission("Работа в фоне без сна", battery) {
                    open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                }
            }
            item { Permission("Плавающий пинг", overlay) { open(Settings.ACTION_MANAGE_OVERLAY_PERMISSION) } }
            item {
                Permission("Уведомления", notify) {
                    if (Build.VERSION.SDK_INT >= 33) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            item { Text("Выберите игру", color = Muted, fontSize = 12.sp) }
            items(apps, key = { it.first }) { (pkg, label) ->
                Card3D {
                    Text(label, color = TextMain, modifier = Modifier.weight(1f))
                    Checkbox(pkg in selected, { checked ->
                        selected = if (checked) selected + pkg else selected - pkg
                        ShieldVpnService.save(this@MainActivity, selected)
                        if (ShieldVpnService.running) ShieldVpnService.start(this@MainActivity)
                    })
                }
            }
        }
    }

    @Composable
    private fun Permission(title: String, granted: Boolean, request: () -> Unit) = Card3D {
        Text(title, color = TextMain, modifier = Modifier.weight(1f))
        TextButton(request, enabled = !granted) { Text(if (granted) "Разрешено" else "Разрешить") }
    }

    @Composable
    private fun Card3D(content: @Composable RowScope.() -> Unit) {
        val shape = RoundedCornerShape(15.dp)
        Row(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF14161B), Color(0xFF08090C))), shape)
                .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}
