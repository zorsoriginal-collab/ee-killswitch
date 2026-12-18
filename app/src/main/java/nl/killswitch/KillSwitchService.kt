package nl.killswitch

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class KillSwitchService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var checkJob: Job? = null
    private var lastBlockAt = 0L

    // Только смена самой сети (включили/выключили VPN, Wi-Fi <-> мобильная),
    // а не любые мелкие изменения её свойств.
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onNetworkChanged()
        override fun onLost(network: Network) = onNetworkChanged()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        getSystemService(ConnectivityManager::class.java)
            .registerDefaultNetworkCallback(netCallback)
        // Пока страна не подтверждена, Claude приостановлен (если есть Shizuku).
        scope.launch { Suspender.sync() }
        recheck(force = true)
        // Периодическая перепроверка: IP мог смениться без смены сети.
        scope.launch {
            while (true) {
                delay(Config.CACHE_TTL_MS / 2)
                recheck(force = false)
            }
        }
    }

    override fun onDestroy() {
        runCatching {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(netCallback)
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || !isProtected(pkg)) return

        if (GeoChecker.isAllowed()) {
            // Разрешённая страна подтверждена. Если результат старый, перепроверяем в фоне.
            if (GeoChecker.isStale()) recheck(force = false)
            return
        }
        block(pkg, checking = true)
        recheck(force = false)
    }

    private fun isProtected(pkg: String): Boolean = when (pkg) {
        in Config.BLOCKED_APPS -> true
        in Config.BROWSERS -> rootInActiveWindow?.let { containsDomain(it, 0) } ?: false
        else -> false
    }

    private fun protectedInForeground(): String? =
        rootInActiveWindow?.packageName?.toString()?.takeIf { isProtected(it) }

    /** Ищет в окне браузера адресную строку с claude.ai. */
    private fun containsDomain(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 25) return false
        val id = node.viewIdResourceName.orEmpty()
        val text = node.text?.toString().orEmpty().lowercase()
        val isUrlField = id.contains("url", true) || id.contains("address", true) ||
            id.contains("location", true) || id.contains("toolbar", true)
        if (isUrlField && Config.BLOCKED_DOMAINS.any { text.contains(it) }) return true
        for (i in 0 until node.childCount) {
            if (containsDomain(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun onNetworkChanged() {
        GeoChecker.invalidate()
        scope.launch {
            Suspender.sync()
            protectedInForeground()?.let { block(it, checking = true) }
            recheck(force = true)
        }
    }

    private fun recheck(force: Boolean) {
        if (!force && checkJob?.isActive == true) return
        checkJob?.cancel()
        checkJob = scope.launch {
            val country = GeoChecker.check()
            Suspender.sync()
            sendBroadcast(
                Intent(BlockActivity.ACTION_RESULT).setPackage(packageName)
                    .putExtra(BlockActivity.EXTRA_COUNTRY, country)
            )
            if (!Config.isAllowedCountry(country)) {
                protectedInForeground()?.let { block(it, checking = false) }
            }
        }
    }

    private fun block(pkg: String, checking: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastBlockAt < 800) return
        lastBlockAt = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        startActivity(
            Intent(this, BlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(BlockActivity.EXTRA_PACKAGE, pkg)
                .putExtra(BlockActivity.EXTRA_CHECKING, checking)
                .putExtra(BlockActivity.EXTRA_COUNTRY, GeoChecker.lastCountry)
        )
    }
}
