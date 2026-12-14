package ee.killswitch

object Config {
    /** Разрешённая страна (ISO 3166-1 alpha-2). */
    const val ALLOWED_COUNTRY = "EE"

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
