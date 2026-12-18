package nl.killswitch

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * Определяет страну внешнего IP. Все сервисы опрашиваются параллельно;
 * результат готов, как только двое ответили одинаково. Если ответил один
 * (остальные упали), берём его. Если ответы расходятся или нет ни одного,
 * возвращаем null, и kill switch считает это «страна не разрешена».
 */
object GeoChecker {

    private class Provider(val name: String, val url: String, val parse: (String) -> String?)
    private class Answer(val name: String, val country: String?, val note: String)

    private val twoLetter: (String) -> String? = { b ->
        b.trim().uppercase().takeIf { Regex("[A-Z]{2}").matches(it) }
    }
    private fun json(key: String): (String) -> String? = { b ->
        Regex("\"$key\"\\s*:\\s*\"([A-Za-z]{2})\"").find(b)?.groupValues?.get(1)?.uppercase()
    }

    private val providers = listOf(
        Provider("cloudflare", "https://www.cloudflare.com/cdn-cgi/trace") { b ->
            Regex("loc=([A-Z]{2})").find(b)?.groupValues?.get(1)
        },
        Provider("ipinfo", "https://ipinfo.io/country", twoLetter),
        Provider("country.is", "https://api.country.is/", json("country")),
        Provider("ipwho", "https://ipwho.is/", json("country_code")),
        Provider("ifconfig.co", "https://ifconfig.co/country-iso", twoLetter),
    )

    @Volatile var lastCountry: String? = null; private set
    @Volatile var lastCheckedAt: Long = 0L; private set
    @Volatile var lastReport: String = ""; private set
    @Volatile private var generation = 0

    /** Сеть изменилась: прежнему результату верить нельзя. */
    fun invalidate() {
        generation++
        lastCountry = null
        lastCheckedAt = 0L
    }

    fun isAllowed(): Boolean = Config.isAllowedCountry(lastCountry)

    /** Результат подтверждён, но давно: можно пускать, а перепроверку сделать в фоне. */
    fun isStale(): Boolean = System.currentTimeMillis() - lastCheckedAt > Config.CACHE_TTL_MS

    suspend fun check(): String? {
        val gen = generation
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val channel = Channel<Answer>(providers.size)
        providers.forEach { p ->
            scope.launch {
                val a = try {
                    val c = p.parse(fetch(p.url))
                    Answer(p.name, c, c ?: "нет кода в ответе")
                } catch (e: Exception) {
                    Answer(p.name, null, e.javaClass.simpleName)
                }
                channel.trySend(a)
            }
        }
        val counts = HashMap<String, Int>()
        val report = StringBuilder()
        var winner: String? = null
        try {
            var received = 0
            while (received < providers.size && winner == null) {
                val a = channel.receive()
                received++
                report.append(a.name).append(": ").append(a.note).append('\n')
                a.country?.let { c ->
                    val n = (counts[c] ?: 0) + 1
                    counts[c] = n
                    if (n >= 2) winner = c
                }
            }
        } finally {
            scope.cancel()
        }
        val country = winner ?: counts.keys.singleOrNull()
        if (gen == generation) {
            lastCountry = country
            lastCheckedAt = System.currentTimeMillis()
            lastReport = report.toString().trim()
        }
        return country
    }

    private fun fetch(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 3000
        c.readTimeout = 3000
        c.useCaches = false
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Mobile")
        c.setRequestProperty("Accept", "*/*")
        return try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
