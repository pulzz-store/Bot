package id.pulzzstore.asistenjp.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import id.pulzzstore.asistenjp.R
import id.pulzzstore.asistenjp.core.BotRuntimeState
import id.pulzzstore.asistenjp.core.BotStatus
import id.pulzzstore.asistenjp.data.BotPreferences
import id.pulzzstore.asistenjp.service.FloatingOverlayService
import id.pulzzstore.asistenjp.service.JpAccessibilityService

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: BotPreferences

    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissions()
        }

    private val stateListener: () -> Unit = { refreshLiveStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = BotPreferences(this)

        setupSegmentedTabs()
        setupPermissionButtons()
        setupControlActions()
        setupSettingsActions()
        loadAllFieldsFromPrefs()
    }

    override fun onResume() {
        super.onResume()
        BotRuntimeState.addListener(stateListener)
        refreshPermissions()
        refreshLiveStatus()
        renderManualAdmins()
        renderBlacklist()
    }

    override fun onPause() {
        BotRuntimeState.removeListener(stateListener)
        super.onPause()
    }

    private fun setupSegmentedTabs() {
        val tabControl = findViewById<TextView>(R.id.tabControl)
        val tabSettings = findViewById<TextView>(R.id.tabSettings)
        val containerControl = findViewById<View>(R.id.containerControl)
        val containerSettings = findViewById<View>(R.id.containerSettings)

        fun selectTab(isControl: Boolean) {
            containerControl.visibility = if (isControl) View.VISIBLE else View.GONE
            containerSettings.visibility = if (isControl) View.GONE else View.VISIBLE
            tabControl.setBackgroundResource(if (isControl) R.drawable.bg_segmented_active else 0)
            tabSettings.setBackgroundResource(if (!isControl) R.drawable.bg_segmented_active else 0)
            tabControl.setTextColor(ContextCompat.getColor(this, if (isControl) R.color.text_primary else R.color.text_secondary))
            tabSettings.setTextColor(ContextCompat.getColor(this, if (!isControl) R.color.text_primary else R.color.text_secondary))
        }

        tabControl.setOnClickListener { selectTab(true) }
        tabSettings.setOnClickListener { selectTab(false) }
    }

    @SuppressLint("BatteryLife")
    private fun setupPermissionButtons() {
        findViewById<View>(R.id.btnPermAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<View>(R.id.btnPermOverlay).setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
        findViewById<View>(R.id.btnPermBattery).setOnClickListener {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        findViewById<View>(R.id.btnPermNotif).setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Toast.makeText(this, "Izin notifikasi otomatis aktif.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupControlActions() {
        findViewById<View>(R.id.btnSaveFallback).setOnClickListener {
            val txt = findViewById<EditText>(R.id.etFallbackText).text.toString()
            prefs.fallbackText = txt
            toast("Teks fallback disimpan.")
        }

        findViewById<View>(R.id.btnStartPause).setOnClickListener {
            if (!isAccessibilityEnabled()) {
                toast("Aktifkan Aksesibilitas Asisten JP dulu.")
                return@setOnClickListener
            }
            if (BotRuntimeState.status == BotStatus.RUNNING || BotRuntimeState.status == BotStatus.RESTING) {
                JpAccessibilityService.pauseAutomation()
            } else {
                JpAccessibilityService.startAutomation()
            }
        }

        findViewById<View>(R.id.btnOpenOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                toast("Aktifkan izin Overlay Layar terlebih dahulu.")
                return@setOnClickListener
            }
            val intent = Intent(this, FloatingOverlayService::class.java)
            ContextCompat.startForegroundService(this, intent)
            toast("Overlay ditampilkan di pojok kanan bawah aman.")
        }

        findViewById<View>(R.id.btnResetCheckpoint).setOnClickListener {
            prefs.resetDailyCheckpoint()
            BotRuntimeState.log("Checkpoint harian direset.")
            refreshLiveStatus()
            toast("Checkpoint harian direset.")
        }

        findViewById<View>(R.id.btnAddAdmin).setOnClickListener {
            val input = findViewById<EditText>(R.id.etAddAdmin)
            val name = input.text.toString().trim()
            if (name.isEmpty()) return@setOnClickListener
            prefs.addManualAdmin(name)
            input.setText("")
            renderManualAdmins()
            toast("Admin JP ditambahkan.")
        }

        findViewById<View>(R.id.btnClearLog).setOnClickListener {
            BotRuntimeState.clearLogs()
        }
    }

    private fun setupSettingsActions() {
        findViewById<Switch>(R.id.swSkipGroups).setOnCheckedChangeListener { _, isChecked ->
            prefs.skipGroups = isChecked
        }
        findViewById<Switch>(R.id.swOnlyRightBubble).setOnCheckedChangeListener { _, isChecked ->
            prefs.onlyRightBubble = isChecked
        }
        findViewById<Switch>(R.id.swUseBlacklist).setOnCheckedChangeListener { _, isChecked ->
            prefs.useBlacklist = isChecked
        }

        findViewById<View>(R.id.btnAddBlacklist).setOnClickListener {
            val input = findViewById<EditText>(R.id.etAddBlacklist)
            val name = input.text.toString().trim()
            if (name.isEmpty()) return@setOnClickListener
            prefs.addBlacklist(name)
            input.setText("")
            renderBlacklist()
            toast("Ditambahkan ke blacklist.")
        }

        findViewById<View>(R.id.btnSaveTiming).setOnClickListener {
            val minD = findViewById<EditText>(R.id.etMinDelay).text.toString().toIntOrNull() ?: 8
            val maxD = findViewById<EditText>(R.id.etMaxDelay).text.toString().toIntOrNull() ?: 15
            val actM = findViewById<EditText>(R.id.etActiveMinutes).text.toString().toIntOrNull() ?: 10
            val rstM = findViewById<EditText>(R.id.etRestMinutes).text.toString().toIntOrNull() ?: 3
            val maxDay = findViewById<EditText>(R.id.etMaxDaily).text.toString().toIntOrNull() ?: 150
            prefs.minDelaySec = minD
            prefs.maxDelaySec = maxD
            prefs.activeMinutes = actM
            prefs.restMinutes = rstM
            prefs.maxDaily = maxDay
            toast("Setelan waktu disimpan.")
        }

        findViewById<View>(R.id.btnSaveKeywords).setOnClickListener {
            prefs.kwJasun = findViewById<EditText>(R.id.etKwJasun).text.toString()
            prefs.kwSerba3k = findViewById<EditText>(R.id.etKwSerba3k).text.toString()
            prefs.kwBrand = findViewById<EditText>(R.id.etKwBrand).text.toString()
            prefs.kwFormat = findViewById<EditText>(R.id.etKwFormat).text.toString()
            prefs.kwPhone = findViewById<EditText>(R.id.etKwPhone).text.toString()
            prefs.kwCustom = findViewById<EditText>(R.id.etKwCustom).text.toString()
            prefs.kwBlocked = findViewById<EditText>(R.id.etKwBlocked).text.toString()
            prefs.systemSkip = findViewById<EditText>(R.id.etSystemSkip).text.toString()
            toast("Semua kata kunci disimpan.")
        }

        findViewById<View>(R.id.btnResetKeywords).setOnClickListener {
            prefs.resetKeywordsToDefault()
            loadKeywordFields()
            toast("Kunci dikembalikan ke default.")
        }
    }

    private fun loadAllFieldsFromPrefs() {
        findViewById<EditText>(R.id.etFallbackText).setText(prefs.fallbackText)
        findViewById<Switch>(R.id.swSkipGroups).isChecked = prefs.skipGroups
        findViewById<Switch>(R.id.swOnlyRightBubble).isChecked = prefs.onlyRightBubble
        findViewById<Switch>(R.id.swUseBlacklist).isChecked = prefs.useBlacklist
        findViewById<EditText>(R.id.etMinDelay).setText(prefs.minDelaySec.toString())
        findViewById<EditText>(R.id.etMaxDelay).setText(prefs.maxDelaySec.toString())
        findViewById<EditText>(R.id.etActiveMinutes).setText(prefs.activeMinutes.toString())
        findViewById<EditText>(R.id.etRestMinutes).setText(prefs.restMinutes.toString())
        findViewById<EditText>(R.id.etMaxDaily).setText(prefs.maxDaily.toString())
        loadKeywordFields()
    }

    private fun loadKeywordFields() {
        findViewById<EditText>(R.id.etKwJasun).setText(prefs.kwJasun)
        findViewById<EditText>(R.id.etKwSerba3k).setText(prefs.kwSerba3k)
        findViewById<EditText>(R.id.etKwBrand).setText(prefs.kwBrand)
        findViewById<EditText>(R.id.etKwFormat).setText(prefs.kwFormat)
        findViewById<EditText>(R.id.etKwPhone).setText(prefs.kwPhone)
        findViewById<EditText>(R.id.etKwCustom).setText(prefs.kwCustom)
        findViewById<EditText>(R.id.etKwBlocked).setText(prefs.kwBlocked)
        findViewById<EditText>(R.id.etSystemSkip).setText(prefs.systemSkip)
    }

    private fun refreshPermissions() {
        val acc = isAccessibilityEnabled()
        val ovl = Settings.canDrawOverlays(this)
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val bat = pm.isIgnoringBatteryOptimizations(packageName)
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true

        findViewById<TextView>(R.id.tvPermAccessibility).text = "Aksesibilitas: ${if (acc) "Aktif" else "Mati"}"
        findViewById<TextView>(R.id.tvPermOverlay).text = "Overlay Layar: ${if (ovl) "Aktif" else "Mati"}"
        findViewById<TextView>(R.id.tvPermBattery).text = "Baterai Tanpa Batas: ${if (bat) "Aktif" else "Belum"}"
        findViewById<TextView>(R.id.tvPermNotif).text = "Notifikasi: ${if (notif) "Aktif" else "Belum"}"
    }

    private fun refreshLiveStatus() {
        val fwd = prefs.getForwardCountToday()
        val fb = prefs.getFallbackCountToday()
        val total = fwd + fb
        val activeName = BotRuntimeState.activeChatName.ifBlank { "-" }

        findViewById<TextView>(R.id.tvBadgeToday).text = "$total terkirim"
        findViewById<TextView>(R.id.tvLiveState).text = BotRuntimeState.statusLabel
        findViewById<TextView>(R.id.tvLiveCycle).text =
            if (BotRuntimeState.status == BotStatus.RESTING) "Sisa: ${BotRuntimeState.restRemainingSec}d"
            else "Aktif: ${BotRuntimeState.activeCycleMinutes}m"
        findViewById<TextView>(R.id.tvLiveStats).text = "Forward: $fwd  ·  Fallback: $fb  ·  Chat: $activeName"
        findViewById<TextView>(R.id.tvLog).text = BotRuntimeState.getLogText()

        val dot = findViewById<View>(R.id.liveDot)
        val colorRes = when (BotRuntimeState.status) {
            BotStatus.RUNNING -> R.color.accent_green
            BotStatus.RESTING, BotStatus.PAUSED -> R.color.accent_amber
            BotStatus.DONE -> R.color.accent_blue
            BotStatus.IDLE -> R.color.text_muted
        }
        (dot.background as? GradientDrawable)?.setColor(ContextCompat.getColor(this, colorRes))

        val btnStart = findViewById<TextView>(R.id.btnStartPause)
        val isActive = BotRuntimeState.status == BotStatus.RUNNING || BotRuntimeState.status == BotStatus.RESTING
        btnStart.text = if (isActive) "Jeda" else "Mulai"
        btnStart.setBackgroundResource(if (isActive) R.drawable.bg_btn_amber else R.drawable.bg_btn_primary)

        val autoAdmins = prefs.getAutoAdminsToday()
        findViewById<TextView>(R.id.tvAutoAdmins).text =
            if (autoAdmins.isEmpty()) "Terdeteksi otomatis hari ini: belum ada"
            else "Terdeteksi otomatis hari ini (${autoAdmins.size}): ${autoAdmins.take(8).joinToString(", ")}"
    }

    private fun renderManualAdmins() {
        val container = findViewById<LinearLayout>(R.id.listManualAdmins)
        container.removeAllViews()
        val list = prefs.getManualAdmins()
        if (list.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Belum ada Admin JP manual."
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            }
            container.addView(empty)
            return
        }
        for (name in list) {
            container.addView(createChipRow(name) {
                prefs.removeManualAdmin(name)
                renderManualAdmins()
            })
        }
    }

    private fun renderBlacklist() {
        val container = findViewById<LinearLayout>(R.id.listBlacklist)
        container.removeAllViews()
        val list = prefs.getBlacklist()
        if (list.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Daftar blacklist kosong."
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_muted))
            }
            container.addView(empty)
            return
        }
        for (name in list) {
            container.addView(createChipRow(name) {
                prefs.removeBlacklist(name)
                renderBlacklist()
            })
        }
    }

    private fun createChipRow(label: String, onRemove: () -> Unit): View {
        val dp = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_chip_item)
            setPadding((10 * dp).toInt(), (6 * dp).toInt(), (10 * dp).toInt(), (6 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (6 * dp).toInt()
            }

            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })

            addView(TextView(this@MainActivity).apply {
                text = "Hapus"
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_red))
                setPadding((8 * dp).toInt(), (2 * dp).toInt(), (4 * dp).toInt(), (2 * dp).toInt())
                setOnClickListener { onRemove() }
            })
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.contains("$packageName/${JpAccessibilityService::class.java.name}")
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
