package nl.killswitch

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BlockActivity : Activity() {

    companion object {
        const val ACTION_RESULT = "nl.killswitch.RESULT"
        const val EXTRA_PACKAGE = "pkg"
        const val EXTRA_CHECKING = "checking"
        const val EXTRA_COUNTRY = "country"
    }

    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var title: TextView
    private lateinit var info: TextView
    private lateinit var openBtn: Button
    private var targetPkg: String? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val country = i.getStringExtra(EXTRA_COUNTRY)
            show(country, false)
            // Разрешённая страна подтверждена: сразу возвращаем пользователя в Claude.
            if (Config.isAllowedCountry(country) && targetPkg != null) openTarget()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        title = TextView(this).apply { textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER }
        info = TextView(this).apply { textSize = 16f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER; setPadding(0, pad, 0, pad) }
        val retry = Button(this).apply { text = "Проверить снова"; setOnClickListener { runCheck() } }
        openBtn = Button(this).apply { text = "Открыть"; setOnClickListener { openTarget() } }
        val close = Button(this).apply { text = "Закрыть"; setOnClickListener { finish() } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(140, 20, 20))
            setPadding(pad, pad, pad, pad)
            addView(title); addView(info); addView(retry); addView(openBtn); addView(close)
        })
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        targetPkg = i.getStringExtra(EXTRA_PACKAGE) ?: targetPkg
        show(i.getStringExtra(EXTRA_COUNTRY), i.getBooleanExtra(EXTRA_CHECKING, false))
    }

    override fun onStart() {
        super.onStart()
        val f = IntentFilter(ACTION_RESULT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, f)
    }

    override fun onStop() {
        unregisterReceiver(receiver)
        super.onStop()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun runCheck() {
        show(null, true)
        scope.launch {
            val c = GeoChecker.check()
            show(c, false)
            if (Config.isAllowedCountry(c) && targetPkg != null) openTarget()
        }
    }

    private fun show(country: String?, checking: Boolean) {
        val ok = !checking && Config.isAllowedCountry(country)
        title.text = when {
            checking -> "Проверяю IP…"
            ok -> "Страна IP разрешена ✓"
            else -> "Claude заблокирован"
        }
        info.text = when {
            checking -> "Claude закрыт, пока не подтвердится, что IP из разрешённой страны."
            ok -> "Можно открывать."
            country == null -> "Не удалось определить страну IP. Проверьте интернет."
            else -> "Текущий IP: $country. Выключите VPN и нажмите «Проверить снова»."
        }
        openBtn.isEnabled = ok
        window.decorView.setBackgroundColor(if (ok) Color.rgb(20, 110, 50) else Color.rgb(140, 20, 20))
    }

    private fun openTarget() {
        if (!GeoChecker.isAllowed()) { runCheck(); return }
        val pkg = targetPkg
        val launch = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (launch != null) startActivity(launch)
        finish()
    }
}
