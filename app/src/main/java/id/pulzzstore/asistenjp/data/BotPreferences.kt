package id.pulzzstore.asistenjp.data

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BotPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "asisten_jp_v3_prefs"
        private const val KEY_FALLBACK = "fallback_text"
        private const val KEY_SKIP_GROUPS = "skip_groups"
        private const val KEY_ONLY_RIGHT = "only_right_bubble"
        private const val KEY_USE_BLACKLIST = "use_blacklist"
        private const val KEY_MIN_DELAY = "min_delay_sec"
        private const val KEY_MAX_DELAY = "max_delay_sec"
        private const val KEY_ACTIVE_MIN = "active_minutes"
        private const val KEY_REST_MIN = "rest_minutes"
        private const val KEY_MAX_DAILY = "max_daily"

        private const val KEY_KW_JASUN = "kw_jasun"
        private const val KEY_KW_SERBA3K = "kw_serba3k"
        private const val KEY_KW_BRAND = "kw_brand"
        private const val KEY_KW_FORMAT = "kw_format"
        private const val KEY_KW_PHONE = "kw_phone"
        private const val KEY_KW_CUSTOM = "kw_custom"
        private const val KEY_KW_BLOCKED = "kw_blocked"
        private const val KEY_SYSTEM_SKIP = "system_skip"

        private const val KEY_BLACKLIST = "blacklist_set"
        private const val KEY_MANUAL_ADMINS = "manual_admins_set"

        private const val KEY_DATE = "checkpoint_date"
        private const val KEY_DONE_CHATS = "done_chats_today"
        private const val KEY_AUTO_ADMINS = "auto_admins_today"
        private const val KEY_FWD_COUNT = "forward_count_today"
        private const val KEY_FB_COUNT = "fallback_count_today"
    }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun ensureDateCurrent() {
        val today = todayKey()
        val saved = prefs.getString(KEY_DATE, null)
        if (saved != today) {
            prefs.edit()
                .putString(KEY_DATE, today)
                .putStringSet(KEY_DONE_CHATS, emptySet())
                .putStringSet(KEY_AUTO_ADMINS, emptySet())
                .putInt(KEY_FWD_COUNT, 0)
                .putInt(KEY_FB_COUNT, 0)
                .apply()
        }
    }

    var fallbackText: String
        get() = prefs.getString(KEY_FALLBACK, DefaultKeywords.FALLBACK_TEXT)
            ?.ifBlank { DefaultKeywords.FALLBACK_TEXT } ?: DefaultKeywords.FALLBACK_TEXT
        set(value) = prefs.edit().putString(KEY_FALLBACK, value.trim().ifBlank { DefaultKeywords.FALLBACK_TEXT }).apply()

    var skipGroups: Boolean
        get() = prefs.getBoolean(KEY_SKIP_GROUPS, true)
        set(value) = prefs.edit().putBoolean(KEY_SKIP_GROUPS, value).apply()

    var onlyRightBubble: Boolean
        get() = prefs.getBoolean(KEY_ONLY_RIGHT, true)
        set(value) = prefs.edit().putBoolean(KEY_ONLY_RIGHT, value).apply()

    var useBlacklist: Boolean
        get() = prefs.getBoolean(KEY_USE_BLACKLIST, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_BLACKLIST, value).apply()

    var minDelaySec: Int
        get() = prefs.getInt(KEY_MIN_DELAY, 8).coerceAtLeast(3)
        set(value) = prefs.edit().putInt(KEY_MIN_DELAY, value.coerceIn(3, 120)).apply()

    var maxDelaySec: Int
        get() = prefs.getInt(KEY_MAX_DELAY, 15).coerceAtLeast(minDelaySec)
        set(value) = prefs.edit().putInt(KEY_MAX_DELAY, value.coerceIn(minDelaySec, 180)).apply()

    var activeMinutes: Int
        get() = prefs.getInt(KEY_ACTIVE_MIN, 10).coerceAtLeast(1)
        set(value) = prefs.edit().putInt(KEY_ACTIVE_MIN, value.coerceIn(1, 120)).apply()

    var restMinutes: Int
        get() = prefs.getInt(KEY_REST_MIN, 3).coerceAtLeast(1)
        set(value) = prefs.edit().putInt(KEY_REST_MIN, value.coerceIn(1, 60)).apply()

    var maxDaily: Int
        get() = prefs.getInt(KEY_MAX_DAILY, 150).coerceAtLeast(1)
        set(value) = prefs.edit().putInt(KEY_MAX_DAILY, value.coerceIn(1, 500)).apply()

    fun getCsv(key: String, default: List<String>): String =
        prefs.getString(key, null) ?: default.joinToString(", ")

    fun parseCsv(raw: String): List<String> =
        raw.split(",", "\n", ";")
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()

    var kwJasun: String
        get() = getCsv(KEY_KW_JASUN, DefaultKeywords.JASUN)
        set(value) = prefs.edit().putString(KEY_KW_JASUN, value).apply()

    var kwSerba3k: String
        get() = getCsv(KEY_KW_SERBA3K, DefaultKeywords.SERBA_3K)
        set(value) = prefs.edit().putString(KEY_KW_SERBA3K, value).apply()

    var kwBrand: String
        get() = getCsv(KEY_KW_BRAND, DefaultKeywords.BRAND)
        set(value) = prefs.edit().putString(KEY_KW_BRAND, value).apply()

    var kwFormat: String
        get() = getCsv(KEY_KW_FORMAT, DefaultKeywords.FORMAT_JP)
        set(value) = prefs.edit().putString(KEY_KW_FORMAT, value).apply()

    var kwPhone: String
        get() = getCsv(KEY_KW_PHONE, DefaultKeywords.OPTIONAL_PHONE)
        set(value) = prefs.edit().putString(KEY_KW_PHONE, value).apply()

    var kwCustom: String
        get() = prefs.getString(KEY_KW_CUSTOM, "") ?: ""
        set(value) = prefs.edit().putString(KEY_KW_CUSTOM, value).apply()

    var kwBlocked: String
        get() = getCsv(KEY_KW_BLOCKED, DefaultKeywords.HARD_BLOCKED)
        set(value) = prefs.edit().putString(KEY_KW_BLOCKED, value).apply()

    var systemSkip: String
        get() = getCsv(KEY_SYSTEM_SKIP, DefaultKeywords.SYSTEM_SKIP)
        set(value) = prefs.edit().putString(KEY_SYSTEM_SKIP, value).apply()

    fun resetKeywordsToDefault() {
        prefs.edit()
            .remove(KEY_KW_JASUN)
            .remove(KEY_KW_SERBA3K)
            .remove(KEY_KW_BRAND)
            .remove(KEY_KW_FORMAT)
            .remove(KEY_KW_PHONE)
            .remove(KEY_KW_CUSTOM)
            .remove(KEY_KW_BLOCKED)
            .remove(KEY_SYSTEM_SKIP)
            .apply()
    }

    fun getBlacklist(): MutableList<String> =
        (prefs.getStringSet(KEY_BLACKLIST, emptySet()) ?: emptySet())
            .toMutableList()
            .sortedBy { it.lowercase(Locale.ROOT) }
            .toMutableList()

    fun addBlacklist(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val set = (prefs.getStringSet(KEY_BLACKLIST, emptySet()) ?: emptySet()).toMutableSet()
        val added = set.add(clean)
        prefs.edit().putStringSet(KEY_BLACKLIST, set).apply()
        return added
    }

    fun removeBlacklist(name: String) {
        val set = (prefs.getStringSet(KEY_BLACKLIST, emptySet()) ?: emptySet()).toMutableSet()
        set.removeAll { it.equals(name, ignoreCase = true) }
        prefs.edit().putStringSet(KEY_BLACKLIST, set).apply()
    }

    fun isBlacklisted(name: String): Boolean {
        if (!useBlacklist) return false
        val target = normalize(name)
        if (target.isEmpty()) return false
        return getBlacklist().any {
            val b = normalize(it)
            b.isNotEmpty() && (target == b || target.contains(b))
        }
    }

    fun getManualAdmins(): MutableList<String> =
        (prefs.getStringSet(KEY_MANUAL_ADMINS, emptySet()) ?: emptySet())
            .toMutableList()
            .sortedBy { it.lowercase(Locale.ROOT) }
            .toMutableList()

    fun addManualAdmin(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val set = (prefs.getStringSet(KEY_MANUAL_ADMINS, emptySet()) ?: emptySet()).toMutableSet()
        val added = set.add(clean)
        prefs.edit().putStringSet(KEY_MANUAL_ADMINS, set).apply()
        return added
    }

    fun removeManualAdmin(name: String) {
        val set = (prefs.getStringSet(KEY_MANUAL_ADMINS, emptySet()) ?: emptySet()).toMutableSet()
        set.removeAll { it.equals(name, ignoreCase = true) }
        prefs.edit().putStringSet(KEY_MANUAL_ADMINS, set).apply()
    }

    fun isManualAdmin(name: String): Boolean {
        val target = normalize(name)
        if (target.isEmpty()) return false
        return getManualAdmins().any {
            val a = normalize(it)
            a.isNotEmpty() && (target == a || target.contains(a))
        }
    }

    fun isSystemName(name: String): Boolean {
        val target = normalize(name)
        if (target.length < 2) return true
        val skipList = parseCsv(systemSkip)
        return skipList.any { skip ->
            val s = normalize(skip)
            s.isNotEmpty() && (target == s || target.startsWith(s))
        }
    }

    fun isChatDoneToday(name: String): Boolean {
        ensureDateCurrent()
        val key = normalize(name)
        val set = prefs.getStringSet(KEY_DONE_CHATS, emptySet()) ?: emptySet()
        return key.isNotEmpty() && set.contains(key)
    }

    fun markChatDoneToday(name: String, isForward: Boolean? = null) {
        ensureDateCurrent()
        val key = normalize(name)
        if (key.isEmpty()) return
        val set = (prefs.getStringSet(KEY_DONE_CHATS, emptySet()) ?: emptySet()).toMutableSet()
        val wasNew = set.add(key)
        val editor = prefs.edit().putStringSet(KEY_DONE_CHATS, set)
        if (wasNew && isForward == true) {
            editor.putInt(KEY_FWD_COUNT, prefs.getInt(KEY_FWD_COUNT, 0) + 1)
            val autos = (prefs.getStringSet(KEY_AUTO_ADMINS, emptySet()) ?: emptySet()).toMutableSet()
            autos.add(name.trim())
            editor.putStringSet(KEY_AUTO_ADMINS, autos)
        } else if (wasNew && isForward == false) {
            editor.putInt(KEY_FB_COUNT, prefs.getInt(KEY_FB_COUNT, 0) + 1)
        }
        editor.apply()
    }

    fun getForwardCountToday(): Int {
        ensureDateCurrent()
        return prefs.getInt(KEY_FWD_COUNT, 0)
    }

    fun getFallbackCountToday(): Int {
        ensureDateCurrent()
        return prefs.getInt(KEY_FB_COUNT, 0)
    }

    fun getTotalSentToday(): Int = getForwardCountToday() + getFallbackCountToday()

    fun getAutoAdminsToday(): List<String> {
        ensureDateCurrent()
        return (prefs.getStringSet(KEY_AUTO_ADMINS, emptySet()) ?: emptySet())
            .sortedBy { it.lowercase(Locale.ROOT) }
    }

    fun resetDailyCheckpoint() {
        prefs.edit()
            .putString(KEY_DATE, todayKey())
            .putStringSet(KEY_DONE_CHATS, emptySet())
            .putStringSet(KEY_AUTO_ADMINS, emptySet())
            .putInt(KEY_FWD_COUNT, 0)
            .putInt(KEY_FB_COUNT, 0)
            .apply()
    }

    private fun normalize(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[*_'`~]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
