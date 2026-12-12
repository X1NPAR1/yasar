package com.x1npar1.yasar.core.log

/**
 * Removes anything that looks like a credential before text reaches logcat, crash reports or the debug screen.
 * Covers Google API keys, NVIDIA keys, bearer tokens, key=/token= query params and registered secret values.
 */
object SecretMasker {
    private val patterns =
        listOf(
            Regex("AIza[0-9A-Za-z_\\-]{20,}"),
            Regex("nvapi-[0-9A-Za-z_\\-]{10,}"),
            Regex("(?i)bearer\\s+[0-9A-Za-z._\\-]{8,}"),
            Regex("sk-[0-9A-Za-z]{16,}"),
        )
    private val queryParam = Regex("(?i)\\b(key|api_key|apikey|token|password)=([^&\\s]+)")

    private val registered = mutableSetOf<String>()

    /** Registers a concrete secret (e.g. a stored API key) so it is masked verbatim everywhere. */
    @Synchronized
    fun register(secret: String) {
        if (secret.length >= 6) registered += secret
    }

    @Synchronized
    fun mask(input: String): String {
        var out = input
        registered.forEach { out = out.replace(it, "***") }
        patterns.forEach { out = it.replace(out, "***") }
        out = queryParam.replace(out) { "${it.groupValues[1]}=***" }
        return out
    }
}
