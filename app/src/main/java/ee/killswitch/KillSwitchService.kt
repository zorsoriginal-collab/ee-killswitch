package ee.killswitch

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class KillSwitchService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var checkJob: Job? = null

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onNetworkChanged()
        override fun onLost(network: Network) = onNetworkChanged()
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = onNetworkChanged()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        getSystemService(ConnectivityManager::class.java)
            .registerDefaultNetworkCallback(netCallback)
        recheck()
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
        if (pkg == packageName) return
        if (!isProtected(pkg)) return
        if (GeoChecker.isAllowedCached()) return

        // Нет свежего подтверждения, что IP эстонский: сразу закрываем, потом проверяем.
        val fresh = GeoChecker.isFresh()
        block(pkg, checking = !fresh)
        if (!fresh) recheck()
    }

    private fun isProtected(pkg: String): Boolean = when (pkg) {
        in Config.BLOCKED_APPS -> true
        in Config.BROWSERS -> rootInActiveWindow?.let { containsDomain(it, 0) } ?: false
        else -> false
    }

    /** Пакет, который сейчас на экране, если это Claude или браузер с claude.ai. */
    private fun protectedInForeground(): String? =
        rootInActiveWindow?.packageName?.toString()?.takeIf { isProtected(it) }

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
            // Если Claude открыт прямо сейчас, выкидываем сразу, не дожидаясь проверки.
            protectedInForeground()?.let { block(it, checking = true) }
            recheck()
        }
    }

    private fun recheck() {
        checkJob?.cancel()
        checkJob = scope.launch {
            val country = GeoChecker.check()
            sendBroadcast(Intent(BlockActivity.ACTION_RESULT).setPackage(packageName)
                .putExtra(BlockActivity.EXTRA_COUNTRY, country))
            val fg = protectedInForeground()
            if (fg != null && country != Config.ALLOWED_COUNTRY) block(fg, checking = false)
        }
    }

    private fun block(pkg: String, checking: Boolean) {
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
