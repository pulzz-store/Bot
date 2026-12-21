package id.pulzzstore.asistenjp.core

import id.pulzzstore.asistenjp.data.BotPreferences
import java.util.Locale

data class MatchResult(
    val matched: Boolean,
    val profile: String = "",
    val hitKeyword: String = "",
    val blockedReason: String = ""
)

class ProductMatcher(private val prefs: BotPreferences) {

    fun match(rawText: String): MatchResult {
        val text = normalize(rawText)
        if (text.length < 4) return MatchResult(false)

        // 1. Hard-block check FIRST (never forward)
        for (blocked in prefs.parseCsv(prefs.kwBlocked)) {
            if (blocked.isNotEmpty() && text.contains(blocked)) {
                return MatchResult(matched = false, blockedReason = blocked)
            }
        }

        // 2. Check profiles (phone number is NOT mandatory!)
        val profiles = listOf(
            "JASUN" to prefs.parseCsv(prefs.kwJasun),
            "SERBA_3K" to prefs.parseCsv(prefs.kwSerba3k),
            "BRAND" to prefs.parseCsv(prefs.kwBrand),
            "CUSTOM" to prefs.parseCsv(prefs.kwCustom),
            "FORMAT_JP" to prefs.parseCsv(prefs.kwFormat),
            "NOMOR_OPSIONAL" to prefs.parseCsv(prefs.kwPhone)
        )

        for ((label, keywords) in profiles) {
            for (kw in keywords) {
                if (kw.isNotEmpty() && text.contains(kw)) {
                    return MatchResult(matched = true, profile = label, hitKeyword = kw)
                }
            }
        }

        return MatchResult(false)
    }

    private fun normalize(input: String): String {
        return input.lowercase(Locale.ROOT)
            .replace(Regex("[*_'`~]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
