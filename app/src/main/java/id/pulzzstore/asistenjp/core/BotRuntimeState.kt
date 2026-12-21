package id.pulzzstore.asistenjp.core

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

enum class BotStatus {
    IDLE,
    RUNNING,
    PAUSED,
    RESTING,
    DONE
}

object BotRuntimeState {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val logs = mutableListOf<String>()
    private const val MAX_LOGS = 80

    @Volatile var status: BotStatus = BotStatus.IDLE
    @Volatile var statusLabel: String = "Siap"
    @Volatile var activeChatName: String = ""
    @Volatile var activeCycleMinutes: Int = 0
    @Volatile var restRemainingSec: Int = 0
    @Volatile var isAccessibilityConnected: Boolean = false

    fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun notifyChanged() {
        mainHandler.post {
            for (listener in listeners) {
                listener.invoke()
            }
        }
    }

    fun log(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        synchronized(logs) {
            logs.add(0, "[$time] $msg")
            if (logs.size > MAX_LOGS) {
                logs.removeAt(logs.lastIndex)
            }
        }
        notifyChanged()
    }

    fun getLogText(): String = synchronized(logs) {
        if (logs.isEmpty()) "Menunggu perintah Mulai..." else logs.joinToString("\n")
    }

    fun clearLogs() {
        synchronized(logs) { logs.clear() }
        notifyChanged()
    }
}
