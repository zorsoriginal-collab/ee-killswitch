package ee.killswitch

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : Activity() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var status: TextView
    private lateinit var ip: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 18f }
        ip = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) }
        val enable = Button(this).apply {
            text = "Открыть настройки спец. возможностей"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        val check = Button(this).apply { text = "Проверить IP"; setOnClickListener { checkIp() } }
        val help = TextView(this).apply {
            textSize = 14f
            text = "Включите службу «EE Kill Switch» в настройках специальных возможностей. " +
                "После этого Claude (приложение и claude.ai в браузерах) будет закрываться, " +
                "если внешний IP не из Эстонии или страну не удалось определить."
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            addView(status); addView(ip); addView(enable); addView(check); addView(help)
        })
    }

    override fun onResume() {
        super.onResume()
        status.text = if (serviceEnabled()) "Служба: включена ✓" else "Служба: ВЫКЛЮЧЕНА"
        checkIp()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun checkIp() {
        ip.text = "IP: проверяю…"
        scope.launch {
            val c = GeoChecker.check()
            ip.text = "Страна IP: ${c ?: "не определена"}" +
                (if (c == Config.ALLOWED_COUNTRY) " ✓" else " ✗") +
                "\n\n" + GeoChecker.lastReport
        }
    }

    private fun serviceEnabled(): Boolean =
        getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == packageName }
}
