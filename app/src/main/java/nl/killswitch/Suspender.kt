package nl.killswitch

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/**
 * Приостанавливает приложения Claude через Shizuku (`pm suspend`), пока IP не из разрешённых стран (NL, ES, EE).
 * Приостановленное приложение серое, не запускается и не работает в фоне.
 * Желаемое состояние всегда берётся из GeoChecker внутри блокировки, поэтому
 * параллельные вызовы не могут перепутать порядок.
 */
object Suspender {
    private val mutex = Mutex()
    @Volatile private var applied: Boolean? = null   // true = приостановлено

    fun shizukuRunning(): Boolean = try { Shizuku.pingBinder() } catch (e: Throwable) { false }

    fun shizukuGranted(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    /** Привести состояние Claude в соответствие с текущим результатом проверки IP. */
    suspend fun sync() {
        mutex.withLock {
            val wantSuspended = !GeoChecker.isAllowed()
            if (applied == wantSuspended) return
            if (apply(wantSuspended)) applied = wantSuspended
        }
    }

    /** Аварийно снять приостановку, независимо от IP. */
    suspend fun forceUnsuspend(): Boolean = mutex.withLock {
        val ok = apply(false)
        if (ok) applied = false
        ok
    }

    private suspend fun apply(suspend: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!shizukuGranted()) return@withContext false
        val verb = if (suspend) "suspend" else "unsuspend"
        var ok = true
        for (pkg in Config.BLOCKED_APPS) {
            ok = run("pm $verb --user 0 $pkg") && ok
        }
        ok
    }

    // Shizuku.newProcess закрыт для прямого вызова, но доступен через рефлексию.
    private fun run(cmd: String): Boolean = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        p.inputStream.readBytes()
        p.errorStream.readBytes()
        p.waitFor() == 0
    } catch (e: Throwable) {
        false
    }
}
