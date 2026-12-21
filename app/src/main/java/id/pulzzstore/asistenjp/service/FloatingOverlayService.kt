package id.pulzzstore.asistenjp.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import id.pulzzstore.asistenjp.R
import id.pulzzstore.asistenjp.core.BotRuntimeState
import id.pulzzstore.asistenjp.core.BotStatus
import id.pulzzstore.asistenjp.data.BotPreferences
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: BotPreferences
    private var overlayView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private var blConfirmActive = false

    private val resetBlRunnable = Runnable {
        blConfirmActive = false
        updateOverlayUi()
    }

    private val stateListener: () -> Unit = { updateOverlayUi() }

    override fun onCreate() {
        super.onCreate()
        prefs = BotPreferences(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundNotification()
        if (Settings.canDrawOverlays(this)) {
            showOverlay()
        } else {
            stopSelf()
        }
        BotRuntimeState.addListener(stateListener)
    }

    override fun onDestroy() {
        handler.removeCallbacks(resetBlRunnable)
        BotRuntimeState.removeListener(stateListener)
        overlayView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        overlayView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification() {
        val channelId = "asisten_jp_overlay"
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            channelId,
            getString(R.string.overlay_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
        val notif: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_launcher_jp)
            .setContentTitle("Asisten JP")
            .setContentText("Overlay kontrol aktif")
            .setOngoing(true)
            .build()
        startForeground(1001, notif)
    }

    private fun showOverlay() {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_floating, null)
        overlayView = view

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val dm = resources.displayMetrics
        // BUG FIX #3: Safe initial position at lower-right (72% screen height),
        // completely clear of WhatsApp search bar ("Tanya Meta AI atau Cari")
        // and "Obrolan terbaru" on Forward Picker!
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (12 * dm.density).toInt()
            y = (dm.heightPixels * 0.72f).toInt()
        }
        params = lp

        // Smooth drag handling
        val dragArea = view.findViewById<View>(R.id.overlayDragArea)
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var dragged = false

        dragArea.setOnTouchListener { _, event ->
            val p = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = p.x
                    initialY = p.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (initialTouchX - event.rawX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 4 || abs(dy) > 4) dragged = true
                    p.x = (initialX + dx).coerceAtLeast(0)
                    p.y = (initialY + dy).coerceIn(60, dm.heightPixels - 140)
                    windowManager.updateViewLayout(view, p)
                    true
                }
                MotionEvent.ACTION_UP -> !dragged
                else -> false
            }
        }

        view.findViewById<TextView>(R.id.btnOverlayToggle).setOnClickListener {
            if (BotRuntimeState.status == BotStatus.RUNNING || BotRuntimeState.status == BotStatus.RESTING) {
                JpAccessibilityService.pauseAutomation()
            } else {
                JpAccessibilityService.startAutomation()
            }
        }

        // 2-tap Blacklist confirmation prevents accidental blacklist taps
        view.findViewById<TextView>(R.id.btnOverlayBlacklist).setOnClickListener {
            if (!blConfirmActive) {
                blConfirmActive = true
                updateOverlayUi()
                handler.removeCallbacks(resetBlRunnable)
                handler.postDelayed(resetBlRunnable, 3000L)
                Toast.makeText(this, "Tap BL sekali lagi untuk konfirmasi", Toast.LENGTH_SHORT).show()
            } else {
                handler.removeCallbacks(resetBlRunnable)
                blConfirmActive = false
                val added = JpAccessibilityService.blacklistActiveChat(prefs)
                if (added != null) {
                    Toast.makeText(this, "Blacklist: $added", Toast.LENGTH_SHORT).show()
                }
                updateOverlayUi()
            }
        }

        view.findViewById<TextView>(R.id.btnOverlayClose).setOnClickListener {
            stopSelf()
        }

        windowManager.addView(view, lp)
        updateOverlayUi()
    }

    private fun updateOverlayUi() {
        val view = overlayView ?: return
        val dot = view.findViewById<View>(R.id.overlayStatusDot)
        val txt = view.findViewById<TextView>(R.id.overlayStatusText)
        val btnToggle = view.findViewById<TextView>(R.id.btnOverlayToggle)
        val btnBl = view.findViewById<TextView>(R.id.btnOverlayBlacklist)

        val dotColor = when (BotRuntimeState.status) {
            BotStatus.RUNNING -> R.color.accent_green
            BotStatus.RESTING -> R.color.accent_amber
            BotStatus.PAUSED -> R.color.accent_amber
            BotStatus.DONE -> R.color.accent_blue
            BotStatus.IDLE -> R.color.text_muted
        }
        (dot.background as? GradientDrawable)?.setColor(ContextCompat.getColor(this, dotColor))

        txt.text = BotRuntimeState.statusLabel
        val isActive = BotRuntimeState.status == BotStatus.RUNNING || BotRuntimeState.status == BotStatus.RESTING
        btnToggle.text = if (isActive) "Jeda" else "Mulai"
        btnToggle.setBackgroundResource(
            if (isActive) R.drawable.bg_btn_amber else R.drawable.bg_overlay_btn_primary
        )

        if (blConfirmActive) {
            btnBl.text = "BL?"
            btnBl.setBackgroundResource(R.drawable.bg_overlay_btn_bl_confirm)
            btnBl.setTextColor(0xFFFFFFFF.toInt())
        } else {
            btnBl.text = "BL"
            btnBl.setBackgroundResource(R.drawable.bg_overlay_btn_bl)
            btnBl.setTextColor(ContextCompat.getColor(this, R.color.accent_red))
        }
    }
}
