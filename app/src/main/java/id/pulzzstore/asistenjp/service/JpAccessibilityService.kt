package id.pulzzstore.asistenjp.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import id.pulzzstore.asistenjp.core.BotRuntimeState
import id.pulzzstore.asistenjp.core.BotStatus
import id.pulzzstore.asistenjp.core.ProductMatcher
import id.pulzzstore.asistenjp.data.BotPreferences
import java.util.Locale
import kotlin.random.Random

class JpAccessibilityService : AccessibilityService() {

    private enum class Step {
        IDLE,
        OPEN_WHATSAPP,
        ENSURE_CHAT_TAB,
        WAIT_CHAT_ROWS,
        PICK_CHAT,
        INSIDE_CHAT,
        WAIT_FORWARD_TOOLBAR,
        FORWARD_OPEN_SEARCH,
        FORWARD_TYPE_NAME,
        FORWARD_SELECT_CONTACT,
        FORWARD_PRESS_SEND,
        SEND_FALLBACK,
        BACK_TO_LIST,
        WAIT_DELAY
    }

    companion object {
        private const val WA_PACKAGE = "com.whatsapp"
        @Volatile
        private var instance: JpAccessibilityService? = null

        fun startAutomation() {
            val svc = instance
            if (svc == null) {
                BotRuntimeState.log("Aksesibilitas belum aktif.")
                return
            }
            svc.beginOrResume()
        }

        fun pauseAutomation() {
            val svc = instance ?: return
            svc.pauseInternal()
        }

        fun blacklistActiveChat(prefs: BotPreferences): String? {
            val name = BotRuntimeState.activeChatName.trim()
            if (name.isEmpty()) {
                BotRuntimeState.log("Tidak ada chat aktif untuk di-BL.")
                return null
            }
            prefs.addBlacklist(name)
            BotRuntimeState.log("Blacklist ditambahkan: $name")
            return name
        }
    }

    private lateinit var prefs: BotPreferences
    private lateinit var matcher: ProductMatcher
    private val handler = Handler(Looper.getMainLooper())

    private var step: Step = Step.IDLE
    private var nextStepAfterDelay: Step = Step.ENSURE_CHAT_TAB
    private var delayUntilMs: Long = 0L
    private var stepEnteredAtMs: Long = 0L
    private var activeSessionStartMs: Long = 0L
    private var restUntilMs: Long = 0L
    private var scrollStallCount: Int = 0
    private var lastListSignature: String = ""
    private var currentChatName: String = ""
    private var forwardRetryCount: Int = 0
    private var matchedProfileLabel: String = ""
    private var hideKeyboardTried: Boolean = false

    private val loopRunnable = object : Runnable {
        override fun run() {
            try {
                tick()
            } catch (e: Exception) {
                BotRuntimeState.log("Err: ${e.message?.take(60) ?: "unknown"}")
            }
            handler.postDelayed(this, 650L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        prefs = BotPreferences(this)
        matcher = ProductMatcher(prefs)
        BotRuntimeState.isAccessibilityConnected = true
        BotRuntimeState.log("Aksesibilitas siap.")
        handler.removeCallbacks(loopRunnable)
        handler.postDelayed(loopRunnable, 600L)
    }

    override fun onDestroy() {
        handler.removeCallbacks(loopRunnable)
        if (instance === this) instance = null
        BotRuntimeState.isAccessibilityConnected = false
        BotRuntimeState.status = BotStatus.IDLE
        BotRuntimeState.statusLabel = "Mati"
        BotRuntimeState.notifyChanged()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // State machine driven cleanly by loopRunnable for predictable Oppo A18 timing
    }

    override fun onInterrupt() {
        pauseInternal()
    }

    private fun beginOrResume() {
        val now = System.currentTimeMillis()
        if (BotRuntimeState.status == BotStatus.PAUSED && step != Step.IDLE) {
            BotRuntimeState.status = BotStatus.RUNNING
            BotRuntimeState.statusLabel = "Berjalan"
            if (activeSessionStartMs == 0L) activeSessionStartMs = now
            BotRuntimeState.log("Dilanjutkan.")
            BotRuntimeState.notifyChanged()
            return
        }
        BotRuntimeState.status = BotStatus.RUNNING
        BotRuntimeState.statusLabel = "Buka WA"
        activeSessionStartMs = now
        restUntilMs = 0L
        scrollStallCount = 0
        lastListSignature = ""
        currentChatName = ""
        BotRuntimeState.activeChatName = ""
        BotRuntimeState.log("Mulai otomatisasi JP...")
        launchWhatsApp()
        setStep(Step.OPEN_WHATSAPP)
        BotRuntimeState.notifyChanged()
    }

    private fun pauseInternal() {
        if (BotRuntimeState.status == BotStatus.RUNNING || BotRuntimeState.status == BotStatus.RESTING) {
            BotRuntimeState.status = BotStatus.PAUSED
            BotRuntimeState.statusLabel = "Dijeda"
            BotRuntimeState.log("Dijeda.")
            BotRuntimeState.notifyChanged()
        }
    }

    private fun setStep(newStep: Step) {
        step = newStep
        stepEnteredAtMs = System.currentTimeMillis()
    }

    private fun scheduleDelay(ms: Long, next: Step, label: String) {
        delayUntilMs = System.currentTimeMillis() + ms
        nextStepAfterDelay = next
        BotRuntimeState.statusLabel = label
        setStep(Step.WAIT_DELAY)
        BotRuntimeState.notifyChanged()
    }

    private fun randomActionDelayMs(): Long {
        val min = prefs.minDelaySec.toLong()
        val max = prefs.maxDelaySec.toLong().coerceAtLeast(min)
        val sec = if (min == max) min else Random.nextLong(min, max + 1)
        return sec * 1000L
    }

    private fun launchWhatsApp() {
        val intent = packageManager.getLaunchIntentForPackage(WA_PACKAGE) ?: run {
            BotRuntimeState.log("WhatsApp Biasa tidak ditemukan.")
            BotRuntimeState.status = BotStatus.PAUSED
            BotRuntimeState.statusLabel = "WA hilang"
            BotRuntimeState.notifyChanged()
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(intent)
    }

    private fun tick() {
        val now = System.currentTimeMillis()

        // Rest cycle handling
        if (BotRuntimeState.status == BotStatus.RESTING) {
            val remain = ((restUntilMs - now) / 1000L).toInt().coerceAtLeast(0)
            BotRuntimeState.restRemainingSec = remain
            BotRuntimeState.statusLabel = "Istirahat ${remain}d"
            BotRuntimeState.notifyChanged()
            if (now >= restUntilMs) {
                BotRuntimeState.status = BotStatus.RUNNING
                activeSessionStartMs = now
                restUntilMs = 0L
                BotRuntimeState.log("Istirahat selesai, lanjut scan.")
                setStep(Step.ENSURE_CHAT_TAB)
            }
            return
        }

        if (BotRuntimeState.status != BotStatus.RUNNING) return

        // Daily limit check
        if (prefs.getTotalSentToday() >= prefs.maxDaily) {
            BotRuntimeState.status = BotStatus.DONE
            BotRuntimeState.statusLabel = "Batas harian"
            BotRuntimeState.log("Mencapai batas ${prefs.maxDaily} chat hari ini.")
            BotRuntimeState.notifyChanged()
            return
        }

        // Cycle active minutes -> auto rest
        val activeElapsedMs = now - activeSessionStartMs
        BotRuntimeState.activeCycleMinutes = (activeElapsedMs / 60_000L).toInt()
        if (activeElapsedMs >= prefs.activeMinutes * 60_000L &&
            (step == Step.ENSURE_CHAT_TAB || step == Step.PICK_CHAT || step == Step.WAIT_DELAY)
        ) {
            restUntilMs = now + prefs.restMinutes * 60_000L
            BotRuntimeState.status = BotStatus.RESTING
            BotRuntimeState.log("Istirahat otomatis ${prefs.restMinutes} menit...")
            BotRuntimeState.notifyChanged()
            return
        }

        val root = rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: ""

        // Keep WhatsApp in foreground
        if (pkg != WA_PACKAGE) {
            if (now - stepEnteredAtMs > 2500L) {
                launchWhatsApp()
                stepEnteredAtMs = now
            }
            return
        }

        when (step) {
            Step.WAIT_DELAY -> {
                if (now >= delayUntilMs) {
                    setStep(nextStepAfterDelay)
                }
            }

            Step.OPEN_WHATSAPP -> {
                // Always wait at least 1.5s after launch so Oppo A18 settles WA UI
                if (now - stepEnteredAtMs < 1500L) return
                setStep(Step.ENSURE_CHAT_TAB)
            }

            Step.ENSURE_CHAT_TAB -> {
                // BUG FIX #1: Strictly ensure we are on Chat tab -> "Semua" filter, NEVER Saluran/Pembaruan
                BotRuntimeState.statusLabel = "Cek tab Chat"
                if (isInsideChatRoom(root)) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    scheduleDelay(900L, Step.ENSURE_CHAT_TAB, "Kembali")
                    return
                }
                if (isOnForwardPicker(root)) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    scheduleDelay(900L, Step.ENSURE_CHAT_TAB, "Tutup Teruskan")
                    return
                }

                // If currently on Pembaruan / Saluran / Komunitas / Panggilan, click "Chat" tab
                if (isOnWrongMainTab(root)) {
                    val chatTab = findBottomChatTab(root)
                    if (chatTab != null) {
                        clickNodeOrParent(chatTab)
                        BotRuntimeState.log("Pindah ke tab Chat...")
                        scheduleDelay(1600L, Step.ENSURE_CHAT_TAB, "Ke tab Chat")
                        return
                    } else {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        scheduleDelay(1000L, Step.ENSURE_CHAT_TAB, "Kembali")
                        return
                    }
                }

                // Ensure "Semua" / "All" filter pill is active
                val allPill = findFilterPillAll(root)
                if (allPill != null && !allPill.isSelected) {
                    clickNodeOrParent(allPill)
                    BotRuntimeState.log("Pilih filter Semua...")
                    scheduleDelay(1200L, Step.WAIT_CHAT_ROWS, "Filter Semua")
                    return
                }

                // Wait a moment before trusting rows
                setStep(Step.WAIT_CHAT_ROWS)
            }

            Step.WAIT_CHAT_ROWS -> {
                if (now - stepEnteredAtMs < 1000L) return
                if (isOnWrongMainTab(root)) {
                    setStep(Step.ENSURE_CHAT_TAB)
                    return
                }
                val rows = findChatListRows(root)
                if (rows.isEmpty()) {
                    if (now - stepEnteredAtMs > 5000L) {
                        val chatTab = findBottomChatTab(root)
                        if (chatTab != null) clickNodeOrParent(chatTab)
                        stepEnteredAtMs = now
                    }
                    return
                }
                setStep(Step.PICK_CHAT)
            }

            Step.PICK_CHAT -> {
                BotRuntimeState.statusLabel = "Scan chat"
                if (isOnWrongMainTab(root)) {
                    setStep(Step.ENSURE_CHAT_TAB)
                    return
                }
                val rows = findChatListRows(root)
                if (rows.isEmpty()) {
                    setStep(Step.WAIT_CHAT_ROWS)
                    return
                }

                // Prioritize Manual Admin JP names first
                val manualTarget = rows.firstOrNull { row ->
                    prefs.isManualAdmin(row.name) &&
                        !prefs.isChatDoneToday(row.name) &&
                        !prefs.isBlacklisted(row.name) &&
                        (!prefs.skipGroups || !row.isLikelyGroup)
                }

                val target = manualTarget ?: rows.firstOrNull { row ->
                    !prefs.isChatDoneToday(row.name) &&
                        !prefs.isBlacklisted(row.name) &&
                        (!prefs.skipGroups || !row.isLikelyGroup)
                }

                if (target != null) {
                    currentChatName = target.name
                    BotRuntimeState.activeChatName = currentChatName
                    scrollStallCount = 0
                    matchedProfileLabel = ""
                    forwardRetryCount = 0
                    hideKeyboardTried = false
                    BotRuntimeState.log(
                        if (manualTarget != null) "Buka Admin JP: $currentChatName"
                        else "Buka chat: $currentChatName"
                    )
                    clickNodeOrParent(target.node)
                    scheduleDelay(1400L, Step.INSIDE_CHAT, "Buka chat")
                    return
                }

                // Auto scroll down if all visible chats already processed
                val sig = rows.joinToString("|") { it.name }
                if (sig == lastListSignature) {
                    scrollStallCount++
                } else {
                    lastListSignature = sig
                    scrollStallCount = 0
                }

                if (scrollStallCount >= 4) {
                    BotRuntimeState.status = BotStatus.DONE
                    BotRuntimeState.statusLabel = "Selesai"
                    BotRuntimeState.log("Semua chat selesai diproses hari ini.")
                    BotRuntimeState.notifyChanged()
                    return
                }

                scrollChatListDown(root)
                scheduleDelay(1300L, Step.PICK_CHAT, "Scroll...")
            }

            Step.INSIDE_CHAT -> {
                if (!isInsideChatRoom(root)) {
                    if (now - stepEnteredAtMs > 3500L) {
                        BotRuntimeState.log("Gagal masuk chat, kembali.")
                        setStep(Step.ENSURE_CHAT_TAB)
                    }
                    return
                }

                // Double-check group chat inside room header subtitle
                if (prefs.skipGroups && isCurrentRoomGroup(root)) {
                    BotRuntimeState.log("Skip grup: $currentChatName")
                    prefs.markChatDoneToday(currentChatName, null)
                    setStep(Step.BACK_TO_LIST)
                    return
                }

                val matchBubble = findMatchingBubble(root)
                if (matchBubble != null) {
                    matchedProfileLabel = matchBubble.profile
                    BotRuntimeState.log("Cocok [${matchBubble.profile}]: '${matchBubble.hitKeyword}' -> Forward")
                    val longClicked = longClickBubble(matchBubble.node)
                    if (longClicked) {
                        scheduleDelay(800L, Step.WAIT_FORWARD_TOOLBAR, "Pilih bubble")
                    } else {
                        BotRuntimeState.log("Long-click gagal, kirim fallback.")
                        setStep(Step.SEND_FALLBACK)
                    }
                } else {
                    BotRuntimeState.log("Tidak ada bubble JP -> Fallback")
                    setStep(Step.SEND_FALLBACK)
                }
            }

            Step.WAIT_FORWARD_TOOLBAR -> {
                val fwdBtn = findForwardToolbarButton(root)
                if (fwdBtn != null) {
                    clickNodeOrParent(fwdBtn)
                    scheduleDelay(1100L, Step.FORWARD_OPEN_SEARCH, "Klik Teruskan")
                    return
                }
                if (now - stepEnteredAtMs > 3500L) {
                    BotRuntimeState.log("Tombol Teruskan tak muncul, batal pilih.")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    scheduleDelay(800L, Step.SEND_FALLBACK, "Ke fallback")
                }
            }

            Step.FORWARD_OPEN_SEARCH -> {
                // BUG FIX #2: Ensure we are inside Forward picker and open search input cleanly
                if (findSearchInput(root) != null) {
                    setStep(Step.FORWARD_TYPE_NAME)
                    return
                }
                val searchIcon = findByIdSuffix(root, ":id/menuitem_search")
                    ?: findByContentDesc(root, listOf("cari", "search"))
                if (searchIcon != null) {
                    clickNodeOrParent(searchIcon)
                    scheduleDelay(900L, Step.FORWARD_TYPE_NAME, "Buka cari")
                    return
                }
                if (now - stepEnteredAtMs > 4000L) {
                    BotRuntimeState.log("Search Teruskan tidak ketemu.")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    scheduleDelay(900L, Step.SEND_FALLBACK, "Ke fallback")
                }
            }

            Step.FORWARD_TYPE_NAME -> {
                val searchBox = findSearchInput(root)
                if (searchBox != null) {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, currentChatName)
                    }
                    searchBox.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    BotRuntimeState.log("Cari kontak: $currentChatName")
                    scheduleDelay(1100L, Step.FORWARD_SELECT_CONTACT, "Tunggu hasil")
                    return
                }
                if (now - stepEnteredAtMs > 3500L) {
                    setStep(Step.FORWARD_OPEN_SEARCH)
                }
            }

            Step.FORWARD_SELECT_CONTACT -> {
                // BUG FIX #2: NEVER click clear/close button! Match real result row.
                val targetRow = findForwardPickerContactRow(root, currentChatName)
                if (targetRow != null) {
                    clickNodeOrParent(targetRow)
                    BotRuntimeState.log("Kontak dipilih: $currentChatName")
                    hideKeyboardTried = false
                    scheduleDelay(850L, Step.FORWARD_PRESS_SEND, "Siap Kirim")
                    return
                }

                // If keyboard covers result row, try hiding keyboard safely ONCE
                if (!hideKeyboardTried && now - stepEnteredAtMs > 1800L && isKeyboardLikelyOpen(root)) {
                    hideKeyboardTried = true
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    scheduleDelay(900L, Step.FORWARD_SELECT_CONTACT, "Tutup keyboard")
                    return
                }

                if (now - stepEnteredAtMs > 4500L) {
                    forwardRetryCount++
                    if (forwardRetryCount <= 1) {
                        setStep(Step.FORWARD_TYPE_NAME)
                    } else {
                        BotRuntimeState.log("Kontak tak ketemu di Teruskan -> Fallback")
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        scheduleDelay(900L, Step.SEND_FALLBACK, "Ke fallback")
                    }
                }
            }

            Step.FORWARD_PRESS_SEND -> {
                // BUG FIX #2: Dynamic Send button detection (works whether keyboard is OPEN ~56% Y or CLOSED ~90% Y on Oppo A18!)
                val sendBtn = findDynamicSendButton(root)
                if (sendBtn != null) {
                    val clicked = clickNodeOrTapBounds(sendBtn)
                    if (clicked) {
                        prefs.markChatDoneToday(currentChatName, isForward = true)
                        BotRuntimeState.log("Berhasil FORWARD [$matchedProfileLabel] -> $currentChatName")
                        val waitMs = randomActionDelayMs()
                        BotRuntimeState.log("Jeda ${waitMs / 1000}s...")
                        scheduleDelay(waitMs, Step.BACK_TO_LIST, "Jeda ${waitMs / 1000}d")
                        return
                    }
                }

                // If Send button hidden behind keyboard or not visible yet, hide keyboard safely ONCE and re-query
                if (!hideKeyboardTried && now - stepEnteredAtMs > 1400L && isKeyboardLikelyOpen(root)) {
                    hideKeyboardTried = true
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    scheduleDelay(800L, Step.FORWARD_PRESS_SEND, "Cari tombol Kirim")
                    return
                }

                if (now - stepEnteredAtMs > 4500L) {
                    BotRuntimeState.log("Tombol Kirim tidak terdeteksi, kembali.")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    scheduleDelay(900L, Step.BACK_TO_LIST, "Kembali")
                }
            }

            Step.SEND_FALLBACK -> {
                val entry = findByIdSuffix(root, ":id/entry")
                if (entry != null) {
                    val text = prefs.fallbackText
                    val ok = setTextWithClipboardFallback(entry, text)
                    if (ok) {
                        handler.postDelayed({
                            val freshRoot = rootInActiveWindow
                            val sendBtn = freshRoot?.let { findDynamicSendButton(it) }
                            if (sendBtn != null) {
                                clickNodeOrTapBounds(sendBtn)
                                prefs.markChatDoneToday(currentChatName, isForward = false)
                                BotRuntimeState.log("Terkirim fallback '$text' -> $currentChatName")
                            } else {
                                BotRuntimeState.log("Tombol kirim fallback tidak ketemu.")
                            }
                        }, 450L)
                        val waitMs = randomActionDelayMs()
                        scheduleDelay(waitMs, Step.BACK_TO_LIST, "Jeda ${waitMs / 1000}d")
                        return
                    }
                }
                if (now - stepEnteredAtMs > 3000L) {
                    BotRuntimeState.log("Kotak pesan tidak ketemu, skip sementara.")
                    setStep(Step.BACK_TO_LIST)
                }
            }

            Step.BACK_TO_LIST -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                currentChatName = ""
                BotRuntimeState.activeChatName = ""
                scheduleDelay(1200L, Step.ENSURE_CHAT_TAB, "Kembali list")
            }

            Step.IDLE -> Unit
        }
    }

    // ------------------------------------------------------------------
    // Screen Detection Helpers (Strict tab & dynamic Send button fixes)
    // ------------------------------------------------------------------
    private data class ChatRow(val name: String, val node: AccessibilityNodeInfo, val isLikelyGroup: Boolean)
    private data class BubbleHit(val node: AccessibilityNodeInfo, val profile: String, val hitKeyword: String)

    private fun isInsideChatRoom(root: AccessibilityNodeInfo): Boolean {
        return findByIdSuffix(root, ":id/entry") != null &&
            findByIdSuffix(root, ":id/conversation_contact_name") != null
    }

    private fun isOnForwardPicker(root: AccessibilityNodeInfo): Boolean {
        val texts = mutableListOf<String>()
        collectTexts(root, texts, 0, 5)
        return texts.any {
            val l = it.lowercase(Locale.ROOT)
            l.contains("teruskan ke") || l.contains("forward to") || l.contains("kirim ke")
        }
    }

    private fun isOnWrongMainTab(root: AccessibilityNodeInfo): Boolean {
        // Check bottom navigation selected tab
        val wrongTabs = listOf("pembaruan", "updates", "saluran", "channels", "komunitas", "communities", "panggilan", "calls")
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "")
                .lowercase(Locale.ROOT).trim()
            if (node.isSelected && wrongTabs.any { label == it || label.startsWith(it) }) {
                return true
            }
            val id = node.viewIdResourceName ?: ""
            if (id.contains("newsletter") || id.contains("updates_tab") || id.contains("status_list")) {
                return true
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun findBottomChatTab(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenH = resources.displayMetrics.heightPixels
        val rect = Rect()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "")
                .lowercase(Locale.ROOT).trim()
            if (label == "chat" || label == "chats") {
                node.getBoundsInScreen(rect)
                if (rect.top > (screenH * 0.78f)) {
                    return node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findFilterPillAll(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val screenH = resources.displayMetrics.heightPixels
        val rect = Rect()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val txt = (node.text?.toString() ?: "").lowercase(Locale.ROOT).trim()
            if (txt == "semua" || txt == "all") {
                node.getBoundsInScreen(rect)
                if (rect.top in (screenH * 0.08f).toInt()..(screenH * 0.32f).toInt()) {
                    return node
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findChatListRows(root: AccessibilityNodeInfo): List<ChatRow> {
        val results = mutableListOf<ChatRow>()
        val nameNodes = root.findAccessibilityNodeInfosByViewId("$WA_PACKAGE:id/conversations_row_contact_name")
            ?: emptyList()
        for (n in nameNodes) {
            val name = n.text?.toString()?.trim().orEmpty()
            if (name.isEmpty() || prefs.isSystemName(name)) continue
            val rowContainer = findClickableAncestor(n) ?: n
            val likelyGroup = checkIfRowLooksLikeGroup(rowContainer)
            results.add(ChatRow(name, rowContainer, likelyGroup))
        }
        return results
    }

    private fun checkIfRowLooksLikeGroup(row: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(row)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val id = n.viewIdResourceName ?: ""
            if (id.contains("msg_from_tv") && !n.text.isNullOrBlank()) {
                return true
            }
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun isCurrentRoomGroup(root: AccessibilityNodeInfo): Boolean {
        val statusNode = findByIdSuffix(root, ":id/conversation_contact_status") ?: return false
        val sub = statusNode.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
        return sub.contains("ketuk untuk info grup") ||
            sub.contains("tap here for group info") ||
            sub.contains("anggota") ||
            sub.contains("members") ||
            (sub.contains(",") && (sub.contains("anda") || sub.contains("you")))
    }

    private fun findMatchingBubble(root: AccessibilityNodeInfo): BubbleHit? {
        val screenW = resources.displayMetrics.widthPixels
        val rect = Rect()
        val ids = listOf(":id/message_text", ":id/caption")
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        for (suffix in ids) {
            root.findAccessibilityNodeInfosByViewId("$WA_PACKAGE$suffix")?.let { candidates.addAll(it) }
        }
        // Check newest bubbles first (bottom to top)
        for (node in candidates.reversed()) {
            val txt = node.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) continue
            if (prefs.onlyRightBubble) {
                node.getBoundsInScreen(rect)
                val isRight = rect.centerX() > (screenW * 0.50f) || rect.right >= (screenW * 0.85f)
                if (!isRight) continue
            }
            val result = matcher.match(txt)
            if (result.matched) {
                return BubbleHit(node, result.profile, result.hitKeyword)
            }
        }
        return null
    }

    private fun longClickBubble(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) {
            return node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        }
        // Real long-press gesture at bubble center (reliable on WhatsApp + Oppo A18)
        val path = Path().apply {
            moveTo(rect.exactCenterX(), rect.exactCenterY())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 650L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun findForwardToolbarButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findByIdSuffix(root, ":id/menuitem_forward")
            ?: findByContentDesc(root, listOf("teruskan", "forward"))
    }

    private fun findSearchInput(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findByIdSuffix(root, ":id/search_src_text")
    }

    private fun findForwardPickerContactRow(root: AccessibilityNodeInfo, targetName: String): AccessibilityNodeInfo? {
        val targetNorm = targetName.lowercase(Locale.ROOT).trim()
        val exactIdNodes = root.findAccessibilityNodeInfosByViewId("$WA_PACKAGE:id/contactpicker_row_name")
            ?: emptyList()
        for (n in exactIdNodes) {
            val label = n.text?.toString()?.lowercase(Locale.ROOT)?.trim().orEmpty()
            if (label.isEmpty()) continue
            if (label == targetNorm || label.contains(targetNorm) || targetNorm.contains(label)) {
                return findClickableAncestor(n) ?: n
            }
        }

        // Fallback: scan visible clickable text nodes while STRICTLY excluding clear/close/search bar
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val rect = Rect()
        val screenH = resources.displayMetrics.heightPixels
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val id = (n.viewIdResourceName ?: "").lowercase(Locale.ROOT)
            val desc = (n.contentDescription?.toString() ?: "").lowercase(Locale.ROOT)
            val txt = (n.text?.toString() ?: "").lowercase(Locale.ROOT).trim()
            val isForbidden = id.contains("search_close") || id.contains("clear") || id.contains("search_src") ||
                desc.contains("hapus") || desc.contains("clear") || desc.contains("batal") || desc.contains("cancel")
            if (!isForbidden && txt.isNotEmpty() &&
                (txt == targetNorm || txt.contains(targetNorm))
            ) {
                n.getBoundsInScreen(rect)
                if (rect.top > (screenH * 0.14f)) {
                    return findClickableAncestor(n) ?: n
                }
            }
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun findDynamicSendButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        // 1. Direct WhatsApp Send button ID (works for both closed ~90% Y and open keyboard ~56% Y)
        val byId = findByIdSuffix(root, ":id/send")
            ?: findByIdSuffix(root, ":id/send_btn")
        if (byId != null && byId.isVisibleToUser) return byId

        // 2. Fallback by contentDescription ("Kirim" / "Send"), strictly skipping search/clear nodes
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.isVisibleToUser) {
                val id = (n.viewIdResourceName ?: "").lowercase(Locale.ROOT)
                val desc = (n.contentDescription?.toString() ?: "").lowercase(Locale.ROOT).trim()
                val isBad = id.contains("close") || id.contains("clear") || id.contains("voice") || id.contains("record")
                if (!isBad && (desc == "kirim" || desc == "send" || desc.startsWith("kirim "))) {
                    return n
                }
            }
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun isKeyboardLikelyOpen(root: AccessibilityNodeInfo): Boolean {
        val screenH = resources.displayMetrics.heightPixels
        val rect = Rect()
        root.getBoundsInScreen(rect)
        if (rect.bottom < (screenH * 0.85f)) return true
        // Also check if send button sits high (~45%–70% Y on Oppo A18 when keyboard open)
        val send = findByIdSuffix(root, ":id/send")
        if (send != null) {
            send.getBoundsInScreen(rect)
            if (rect.centerY() in (screenH * 0.40f).toInt()..(screenH * 0.72f).toInt()) {
                return true
            }
        }
        return false
    }

    private fun scrollChatListDown(root: AccessibilityNodeInfo) {
        val listNode = findByIdSuffix(root, ":id/list")
        if (listNode != null && listNode.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            return
        }
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.76f)
            lineTo(w * 0.5f, h * 0.30f)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 420L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun setTextWithClipboardFallback(node: AccessibilityNodeInfo, text: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("jp", text))
        return node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 4) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            cur = cur.parent
            depth++
        }
        return clickNodeOrTapBounds(node)
    }

    private fun clickNodeOrTapBounds(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false
        val path = Path().apply {
            moveTo(rect.exactCenterX(), rect.exactCenterY())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 80L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 5) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return null
    }

    private fun findByIdSuffix(root: AccessibilityNodeInfo, suffix: String): AccessibilityNodeInfo? {
        val list = root.findAccessibilityNodeInfosByViewId("$WA_PACKAGE$suffix")
        return list?.firstOrNull { it.isVisibleToUser } ?: list?.firstOrNull()
    }

    private fun findByContentDesc(root: AccessibilityNodeInfo, keywords: List<String>): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            val desc = (n.contentDescription?.toString() ?: "").lowercase(Locale.ROOT)
            if (desc.isNotEmpty() && keywords.any { desc.contains(it) }) {
                return n
            }
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return null
    }

    private fun collectTexts(root: AccessibilityNodeInfo, out: MutableList<String>, depth: Int, maxDepth: Int) {
        if (depth > maxDepth) return
        root.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        for (i in 0 until root.childCount) {
            root.getChild(i)?.let { collectTexts(it, out, depth + 1, maxDepth) }
        }
    }
}
