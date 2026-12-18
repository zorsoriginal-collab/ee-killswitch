package nl.killswitch

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

class MainActivity : Activity() {

    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var status: TextView
    private lateinit var shizuku: TextView
    private lateinit var ip: TextView

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 18f }
        shizuku = TextView(this).apply { textSize = 18f; setPadding(0, pad / 3, 0, 0) }
        ip = TextView(this).apply { textSize = 16f; setPadding(0, pad / 2, 0, pad / 2) }

        fun btn(label: String, onClick: () -> Unit) =
            Button(this).apply { text = label; setOnClickListener { onClick() } }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            addView(status); addView(shizuku); addView(ip)
            addView(btn("Открыть настройки спец. возможностей") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            addView(btn("Открыть Shizuku") {
                val i = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (i != null) startActivity(i)
                else Toast.makeText(this@MainActivity, "Shizuku не установлен", Toast.LENGTH_LONG).show()
            })
            addView(btn("Разрешить доступ Shizuku") {
                try {
                    if (Suspender.shizukuRunning()) Shizuku.requestPermission(1)
                    else Toast.makeText(this@MainActivity, "Сначала запустите Shizuku", Toast.LENGTH_LONG).show()
                } catch (e: Throwable) { refresh() }
            })
            addView(btn("Проверить IP") { refresh() })
            addView(btn("Аварийно разблокировать Claude") {
                scope.launch {
                    val ok = Suspender.forceUnsuspend()
                    Toast.makeText(this@MainActivity,
                        if (ok) "Claude разблокирован" else "Не вышло: нужен Shizuku",
                        Toast.LENGTH_LONG).show()
                }
            })
            addView(TextView(this@MainActivity).apply {
                textSize = 14f
                setPadding(0, pad / 2, 0, 0)
                text = "1) Включите службу «NL Kill Switch» в спец. возможностях.\n" +
                    "2) Запустите Shizuku и разрешите ему доступ для этого приложения. " +
                    "Тогда Claude (приложение) будет приостанавливаться: серая иконка, не открывается, " +
                    "пока IP не из разрешённых стран (NL, ES, EE).\n" +
                    "3) Без Shizuku работает запасной вариант: Claude закрывается сразу после открытия. " +
                    "Сайт claude.ai в браузере всегда защищён только этим запасным вариантом."
            })
        }
        setContentView(ScrollView(this).apply { addView(col) })
        try { Shizuku.addRequestPermissionResultListener(permListener) } catch (e: Throwable) {}
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        try { Shizuku.removeRequestPermissionResultListener(permListener) } catch (e: Throwable) {}
        scope.cancel()
        super.onDestroy()
    }

    private fun refresh() {
        status.text = if (serviceEnabled()) "Служба: включена ✓" else "Служба: ВЫКЛЮЧЕНА"
        shizuku.text = when {
            Suspender.shizukuGranted() -> "Shizuku: готов ✓ (иконка Claude блокируется)"
            Suspender.shizukuRunning() -> "Shizuku: запущен, нет разрешения ✗"
            else -> "Shizuku: не запущен ✗ (запасной режим)"
        }
        ip.text = "IP: проверяю…"
        scope.launch {
            val c = GeoChecker.check()
            Suspender.sync()
            ip.text = "Страна IP: ${c ?: "не определена"}" +
                (if (Config.isAllowedCountry(c)) " ✓" else " ✗") +
                "\n\n" + GeoChecker.lastReport
        }
    }

    private fun serviceEnabled(): Boolean =
        getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == packageName }
}
