package nl.killswitch

object Config {
    /** Разрешённые страны (ISO 3166-1 alpha-2): Нидерланды, Испания, Эстония. */
    val ALLOWED_COUNTRIES = setOf("NL", "ES", "EE")

    fun isAllowedCountry(country: String?): Boolean = country != null && country in ALLOWED_COUNTRIES

    /** Приложения, которые блокируются целиком. */
    val BLOCKED_APPS = setOf(
        "com.anthropic.claude",
    )

    /** Браузеры: блокируются, только если в адресной строке открыт один из доменов ниже. */
    val BROWSERS = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix",
        "com.sec.android.app.sbrowser", "com.microsoft.emmx", "com.brave.browser",
        "com.opera.browser", "com.vivaldi.browser", "com.yandex.browser",
        "com.duckduckgo.mobile.android", "com.kiwibrowser.browser",
    )
    val BLOCKED_DOMAINS = listOf("claude.ai", "claude.com", "anthropic.com")

    /** Сколько миллисекунд доверяем результату проверки, если сеть не менялась. */
    const val CACHE_TTL_MS = 5 * 60_000L
}
