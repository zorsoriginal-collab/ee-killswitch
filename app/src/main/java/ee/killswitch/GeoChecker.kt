package ee.killswitch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Определяет страну текущего внешнего IP.
 * Опрашивает несколько независимых сервисов; страна принимается, только если
 * хотя бы два ответа совпали (или ответил ровно один). Иначе возвращает null,
 * и kill switch считает это «не Эстония» (fail-closed).
 */
object GeoChecker {

    private val providers: List<Pair<String, (String) -> String?>> = listOf(
        "https://ipinfo.io/country" to { body -> body.trim().takeIf { it.length == 2 } },
        "https://ifconfig.co/country-iso" to { body -> body.trim().takeIf { it.length == 2 } },
        "https://api.country.is/" to { body ->
            Regex("\"country\"\\s*:\\s*\"([A-Z]{2})\"").find(body)?.groupValues?.get(1)
        },
    )

    @Volatile var lastCountry: String? = null; private set
    @Volatile var lastCheckedAt: Long = 0L; private set

    fun invalidate() { lastCheckedAt = 0L }

    fun isFresh(): Boolean =
        lastCheckedAt != 0L && System.currentTimeMillis() - lastCheckedAt < Config.CACHE_TTL_MS

    fun isAllowedCached(): Boolean = isFresh() && lastCountry == Config.ALLOWED_COUNTRY

    suspend fun check(): String? = withContext(Dispatchers.IO) {
        val answers = providers.mapNotNull { (url, parse) ->
            runCatching { parse(fetch(url))?.uppercase() }.getOrNull()
        }
        val country = when {
            answers.isEmpty() -> null
            answers.size == 1 -> answers[0]
            else -> answers.groupingBy { it }.eachCount()
                .filterValues { it >= 2 }.keys.firstOrNull()
        }
        lastCountry = country
        lastCheckedAt = System.currentTimeMillis()
        country
    }

    private fun fetch(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 4000
        c.useCaches = false
        c.setRequestProperty("User-Agent", "curl/8")
        c.setRequestProperty("Accept", "*/*")
        return try {
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
