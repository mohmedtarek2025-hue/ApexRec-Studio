package com.apexrec.studio.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.apexrec.studio.MainActivity
import com.apexrec.studio.R
import com.apexrec.studio.data.ApexSettings
import com.apexrec.studio.data.AudioMode
import com.apexrec.studio.data.EdgeButtonItem
import com.apexrec.studio.data.SettingsRepository
import com.apexrec.studio.engine.RecordingState
import com.apexrec.studio.engine.RecordingStateHolder
import com.apexrec.studio.engine.ScreenRecordService
import com.apexrec.studio.ui.QuickCaptureActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

class EdgePanelService : Service() {

    companion object {
        private const val CHANNEL_ID = "apex_edge_overlay_channel"
        private const val NOTIF_ID = 7002

        fun syncOverlayService(context: Context, shouldRun: Boolean) {
            if (shouldRun && Settings.canDrawOverlays(context)) {
                val intent = Intent(context, EdgePanelService::class.java)
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.stopService(Intent(context, EdgePanelService::class.java))
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var repo: SettingsRepository

    private var currentSettings = ApexSettings()
    private var currentRecState = RecordingState()

    // 1. Edge Handle & Expanded Side Drawer (in-place title updates — ZERO rebuild thrash!)
    private var edgeHandleView: View? = null
    private var edgeHandleParams: WindowManager.LayoutParams? = null
    private var edgePanelView: LinearLayout? = null
    private var edgeTitleView: TextView? = null
    private var isEdgeMenuOpen = false
    private var lastEdgeMenuSignature = ""

    // 2. Draggable Dynamic Top Pill (In-Place Updating — NEVER removeView/addView on ticks!)
    private var pillContainer: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillCollapsedText: TextView? = null
    private var pillExpandedBar: LinearLayout? = null
    private var pillRecBtn: TextView? = null
    private var pillPauseBtn: TextView? = null
    private var pillOverdriveBtn: TextView? = null
    private var pillExpanded = false
    private var pillX = 0
    private var pillY = -1
    private val autoCollapseRunnable = Runnable {
        if (pillExpanded) {
            pillExpanded = false
            updateDynamicPillInPlace()
        }
    }

    // 3. Live Screen Brush Overlay
    private var brushRoot: FrameLayout? = null

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        repo = SettingsRepository(applicationContext)
        pillY = dp(38)
        createChannel()

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, buildOverlayNotification(), fgsType)

        scope.launch {
            combine(repo.settingsFlow, RecordingStateHolder.state) { settings, recState ->
                Pair(settings, recState)
            }.collect { (settings, recState) ->
                currentSettings = settings
                currentRecState = recState

                if (!Settings.canDrawOverlays(this@EdgePanelService)) {
                    stopSelf()
                    return@collect
                }
                if (!settings.edgePanelEnabled && !settings.dynamicPillEnabled) {
                    stopSelf()
                    return@collect
                }

                syncEdgeHandle()
                if (isEdgeMenuOpen) updateEdgeMenuInPlace()
                syncDynamicPill()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    // =========================================================================
    // 1. EDGE HANDLE + CUSTOMIZABLE SIDE PANEL
    // =========================================================================
    @SuppressLint("ClickableViewAccessibility")
    private fun syncEdgeHandle() {
        val shouldShow = currentSettings.edgePanelEnabled &&
            !(currentSettings.edgeStealthHide && currentRecState.isRecording)

        if (!shouldShow) {
            removeEdgeHandle()
            closeEdgeMenu()
            return
        }

        val accent = currentSettings.accentColorLong().toInt()
        val gravitySide = if (currentSettings.edgeSideRight) Gravity.END else Gravity.START

        if (edgeHandleView == null) {
            val handleContainer = FrameLayout(this).apply {
                setPadding(dp(4), dp(8), dp(4), dp(8))
            }
            val bar = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(5), dp(68), Gravity.CENTER)
                background = GradientDrawable().apply {
                    cornerRadius = dp(6).toFloat()
                    setColor(accent)
                }
            }
            handleContainer.addView(bar)
            handleContainer.alpha = currentSettings.edgeOpacity.coerceIn(0.2f, 1.0f)

            val params = WindowManager.LayoutParams(
                dp(20),
                dp(88),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = gravitySide or Gravity.CENTER_VERTICAL
                x = 0
                y = 0
            }

            var startY = 0
            var touchStartX = 0f
            var touchStartY = 0f
            var moved = false

            handleContainer.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startY = params.y
                        touchStartX = event.rawX
                        touchStartY = event.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - touchStartX
                        val dy = event.rawY - touchStartY
                        val swipedInward = if (currentSettings.edgeSideRight) dx < -dp(18) else dx > dp(18)
                        if (swipedInward && abs(dx) > abs(dy)) {
                            moved = true
                            openEdgeMenu()
                            return@setOnTouchListener true
                        }
                        if (abs(dy) > dp(6)) {
                            moved = true
                            params.y = startY + dy.toInt()
                            runCatching { wm.updateViewLayout(handleContainer, params) }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            if (isEdgeMenuOpen) closeEdgeMenu() else openEdgeMenu()
                        }
                        true
                    }
                    else -> false
                }
            }

            runCatching {
                wm.addView(handleContainer, params)
                edgeHandleView = handleContainer
                edgeHandleParams = params
            }
        } else {
            val container = edgeHandleView as? FrameLayout
            val bar = container?.getChildAt(0)
            (bar?.background as? GradientDrawable)?.setColor(
                if (currentRecState.isRecording) Color.parseColor("#FF2A3B") else accent
            )
            container?.alpha = currentSettings.edgeOpacity.coerceIn(0.2f, 1.0f)
            edgeHandleParams?.let { p ->
                val targetGravity = gravitySide or Gravity.CENTER_VERTICAL
                if (p.gravity != targetGravity) {
                    p.gravity = targetGravity
                    runCatching { wm.updateViewLayout(edgeHandleView, p) }
                }
            }
        }
    }

    private fun removeEdgeHandle() {
        edgeHandleView?.let { runCatching { wm.removeView(it) } }
        edgeHandleView = null
        edgeHandleParams = null
    }

    private fun openEdgeMenu() {
        isEdgeMenuOpen = true
        lastEdgeMenuSignature = ""
        updateEdgeMenuInPlace()
    }

    private fun closeEdgeMenu() {
        isEdgeMenuOpen = false
        lastEdgeMenuSignature = ""
        edgeTitleView = null
        edgePanelView?.let { runCatching { wm.removeView(it) } }
        edgePanelView = null
    }

    private fun updateEdgeMenuInPlace() {
        val signature = "${currentSettings.edgeButtons}|${currentSettings.overdriveMode}|${currentSettings.audioMode}|${currentSettings.dynamicPillEnabled}|${currentSettings.edgeSideRight}|${currentSettings.accentKey}|${currentRecState.isRecording}|${currentRecState.isPaused}|${brushRoot != null}"
        if (edgePanelView != null && signature == lastEdgeMenuSignature) {
            // ONLY update the timer text in-place — ZERO WindowManager rebuild!
            edgeTitleView?.text = if (currentRecState.isRecording) {
                "● ${RecordingStateHolder.formatDuration(currentRecState.elapsedSeconds)}"
            } else {
                "APEX PANEL"
            }
            return
        }
        lastEdgeMenuSignature = signature
        rebuildEdgeMenu()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun rebuildEdgeMenu() {
        edgePanelView?.let { runCatching { wm.removeView(it) } }
        edgePanelView = null
        edgeTitleView = null

        val accent = currentSettings.accentColorLong().toInt()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F508090D"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#2BFFFFFF"))
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        val title = TextView(this).apply {
            text = if (currentRecState.isRecording) {
                "● ${RecordingStateHolder.formatDuration(currentRecState.elapsedSeconds)}"
            } else {
                "APEX PANEL"
            }
            setTextColor(if (currentRecState.isRecording) Color.parseColor("#FF2A3B") else Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        edgeTitleView = title

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#AAAAAA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener { closeEdgeMenu() }
        }
        header.addView(title)
        header.addView(closeBtn)
        panel.addView(header)

        val enabledIds = currentSettings.edgeButtons
        val items = EdgeButtonItem.entries.filter { enabledIds.contains(it.id) }
            .ifEmpty { listOf(EdgeButtonItem.RECORD, EdgeButtonItem.OPEN_APP) }

        items.forEach { item ->
            panel.addView(buildEdgeActionButton(item, accent))
        }

        val gravitySide = if (currentSettings.edgeSideRight) Gravity.END else Gravity.START
        val params = WindowManager.LayoutParams(
            dp(174),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = gravitySide or Gravity.CENTER_VERTICAL
            x = dp(10)
            y = edgeHandleParams?.y ?: 0
        }

        panel.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                closeEdgeMenu()
                true
            } else {
                false
            }
        }

        runCatching {
            wm.addView(panel, params)
            edgePanelView = panel
        }
    }

    private fun buildEdgeActionButton(item: EdgeButtonItem, accent: Int): View {
        val isActive = when (item) {
            EdgeButtonItem.RECORD -> currentRecState.isRecording
            EdgeButtonItem.PAUSE -> currentRecState.isPaused
            EdgeButtonItem.OVERDRIVE -> currentSettings.overdriveMode
            EdgeButtonItem.BRUSH -> brushRoot != null
            EdgeButtonItem.PILL -> currentSettings.dynamicPillEnabled
            else -> false
        }

        val labelText = when (item) {
            EdgeButtonItem.RECORD -> if (currentRecState.isRecording) "إيقاف وحفظ" else "بدء التسجيل"
            EdgeButtonItem.PAUSE -> if (currentRecState.isPaused) "استئناف" else "إيقاف مؤقت"
            EdgeButtonItem.OVERDRIVE -> if (currentSettings.overdriveMode) "فائق: مفعل ⚡" else "الأداء الفائق"
            EdgeButtonItem.AUDIO -> "الصوت: ${currentSettings.audioMode.label}"
            EdgeButtonItem.BRUSH -> if (brushRoot != null) "إغلاق الفرشاة" else "فرشاة الرسم"
            EdgeButtonItem.PILL -> if (currentSettings.dynamicPillEnabled) "إخفاء الكبسولة" else "كبسولة علوية"
            EdgeButtonItem.OPEN_APP -> "فتح الاستوديو"
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(9), dp(10), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                if (isActive) {
                    setColor(accent)
                } else {
                    setColor(Color.parseColor("#18FFFFFF"))
                    setStroke(dp(1), Color.parseColor("#24FFFFFF"))
                }
            }
        }

        val badge = TextView(this).apply {
            text = item.badge
            setTextColor(if (isActive) Color.WHITE else accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, dp(8), 0)
        }
        val tv = TextView(this).apply {
            text = labelText
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = if (isActive) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        row.addView(badge)
        row.addView(tv)
        row.setOnClickListener { handleEdgeButtonClick(item) }
        return row
    }

    private fun handleEdgeButtonClick(item: EdgeButtonItem) {
        when (item) {
            EdgeButtonItem.RECORD -> {
                closeEdgeMenu()
                if (currentRecState.isRecording) {
                    ScreenRecordService.stopRecording(applicationContext)
                } else {
                    startActivity(Intent(applicationContext, QuickCaptureActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            }
            EdgeButtonItem.PAUSE -> {
                if (currentRecState.isRecording) {
                    ScreenRecordService.togglePause(applicationContext)
                } else {
                    Toast.makeText(this, "ابدأ التسجيل أولاً", Toast.LENGTH_SHORT).show()
                }
            }
            EdgeButtonItem.OVERDRIVE -> {
                scope.launch { repo.update { it.copy(overdriveMode = !it.overdriveMode) } }
            }
            EdgeButtonItem.AUDIO -> {
                scope.launch {
                    val modes = AudioMode.entries
                    val next = modes[(modes.indexOf(currentSettings.audioMode) + 1) % modes.size]
                    repo.update { it.copy(audioMode = next) }
                }
            }
            EdgeButtonItem.BRUSH -> {
                closeEdgeMenu()
                if (brushRoot == null) openBrushOverlay() else closeBrushOverlay()
            }
            EdgeButtonItem.PILL -> {
                scope.launch { repo.update { it.copy(dynamicPillEnabled = !it.dynamicPillEnabled) } }
            }
            EdgeButtonItem.OPEN_APP -> {
                closeEdgeMenu()
                startActivity(Intent(applicationContext, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        }
    }

    // =========================================================================
    // 2. DRAGGABLE DYNAMIC TOP PILL (CREATED ONCE — IN-PLACE UPDATES ONLY!)
    // =========================================================================
    @SuppressLint("ClickableViewAccessibility")
    private fun syncDynamicPill() {
        val shouldShow = currentSettings.dynamicPillEnabled &&
            !(currentSettings.pillStealthHide && currentRecState.isRecording)

        if (!shouldShow) {
            removeDynamicPill()
            return
        }

        if (pillContainer == null) {
            createDynamicPillOnce()
        }
        updateDynamicPillInPlace()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createDynamicPillOnce() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F008090D"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
        }

        // Collapsed label (Timer + Telemetry)
        val collapsedTv = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        pillCollapsedText = collapsedTv
        container.addView(collapsedTv)

        // Expanded Action Bar (hidden when collapsed)
        val expandedBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }

        val recBtn = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#FF2A3B"))
            }
            setOnClickListener {
                pillExpanded = false
                mainHandler.removeCallbacks(autoCollapseRunnable)
                updateDynamicPillInPlace()
                if (currentRecState.isRecording) {
                    ScreenRecordService.stopRecording(applicationContext)
                } else {
                    startActivity(Intent(applicationContext, QuickCaptureActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                }
            }
        }
        pillRecBtn = recBtn

        val pauseBtn = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(9), dp(4), dp(9), dp(4))
            setOnClickListener {
                scheduleAutoCollapse()
                if (currentRecState.isRecording) {
                    ScreenRecordService.togglePause(applicationContext)
                }
            }
        }
        pillPauseBtn = pauseBtn

        val brushBtn = TextView(this).apply {
            text = "✎"
            setTextColor(Color.parseColor("#00E5FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                pillExpanded = false
                mainHandler.removeCallbacks(autoCollapseRunnable)
                updateDynamicPillInPlace()
                if (brushRoot == null) openBrushOverlay() else closeBrushOverlay()
            }
        }

        val overdriveBtn = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener {
                scheduleAutoCollapse()
                scope.launch { repo.update { it.copy(overdriveMode = !it.overdriveMode) } }
            }
        }
        pillOverdriveBtn = overdriveBtn

        val collapseBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#99A0B2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(dp(8), dp(4), dp(4), dp(4))
            setOnClickListener {
                pillExpanded = false
                mainHandler.removeCallbacks(autoCollapseRunnable)
                updateDynamicPillInPlace()
            }
        }

        expandedBar.addView(recBtn)
        expandedBar.addView(pauseBtn)
        expandedBar.addView(brushBtn)
        expandedBar.addView(overdriveBtn)
        expandedBar.addView(collapseBtn)
        pillExpandedBar = expandedBar
        container.addView(expandedBar)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = pillX
            y = pillY
        }

        // Smooth drag-anywhere + tap-to-expand on the collapsed pill!
        var initX = 0
        var initY = 0
        var downRawX = 0f
        var downRawY = 0f
        var dragged = false

        collapsedTv.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        dragged = true
                        params.x = initX + dx
                        params.y = (initY + dy).coerceAtLeast(dp(8))
                        pillX = params.x
                        pillY = params.y
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        pillExpanded = true
                        updateDynamicPillInPlace()
                        scheduleAutoCollapse()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(container, params)
            pillContainer = container
            pillParams = params
        }
    }

    private fun scheduleAutoCollapse() {
        mainHandler.removeCallbacks(autoCollapseRunnable)
        mainHandler.postDelayed(autoCollapseRunnable, 5000L)
    }

    private fun updateDynamicPillInPlace() {
        val container = pillContainer ?: return
        val accent = currentSettings.accentColorLong().toInt()
        val isRec = currentRecState.isRecording
        val isPaused = currentRecState.isPaused

        // Update border stroke color in-place (zero reallocation!)
        (container.background as? GradientDrawable)?.setStroke(
            dp(1),
            when {
                isRec && isPaused -> Color.parseColor("#FFC107")
                isRec -> Color.parseColor("#FF2A3B")
                else -> accent
            }
        )

        if (!pillExpanded) {
            pillCollapsedText?.visibility = View.VISIBLE
            pillExpandedBar?.visibility = View.GONE

            val label = if (isRec) {
                val timeStr = RecordingStateHolder.formatDuration(currentRecState.elapsedSeconds)
                val icon = if (isPaused) "❚❚" else "●"
                if (currentSettings.pillTelemetryEnabled) {
                    String.format(Locale.US, "%s %s • %.0f°C", icon, timeStr, currentRecState.batteryTempC)
                } else {
                    "$icon $timeStr"
                }
            } else {
                "● APEX"
            }
            pillCollapsedText?.text = label
            pillCollapsedText?.setTextColor(
                when {
                    isRec && isPaused -> Color.parseColor("#FFC107")
                    isRec -> Color.parseColor("#FF4A5A")
                    else -> Color.WHITE
                }
            )
        } else {
            pillCollapsedText?.visibility = View.GONE
            pillExpandedBar?.visibility = View.VISIBLE

            pillRecBtn?.text = if (isRec) "■ إيقاف" else "● ابدأ"
            (pillRecBtn?.background as? GradientDrawable)?.setColor(
                if (isRec) Color.parseColor("#FF2A3B") else accent
            )

            pillPauseBtn?.visibility = if (isRec) View.VISIBLE else View.GONE
            pillPauseBtn?.text = if (isPaused) "▶ استئناف" else "❚❚ مؤقت"

            pillOverdriveBtn?.visibility = if (!isRec) View.VISIBLE else View.GONE
            pillOverdriveBtn?.text = if (currentSettings.overdriveMode) "⚡ فائق" else "⚡ عادي"
            pillOverdriveBtn?.setTextColor(
                if (currentSettings.overdriveMode) Color.parseColor("#FFD600") else Color.LTGRAY
            )
        }
    }

    private fun removeDynamicPill() {
        mainHandler.removeCallbacks(autoCollapseRunnable)
        pillContainer?.let { runCatching { wm.removeView(it) } }
        pillContainer = null
        pillParams = null
        pillCollapsedText = null
        pillExpandedBar = null
        pillRecBtn = null
        pillPauseBtn = null
        pillOverdriveBtn = null
        pillExpanded = false
    }

    // =========================================================================
    // 3. LIVE SCREEN BRUSH OVERLAY
    // =========================================================================
    private fun openBrushOverlay() {
        if (brushRoot != null) return
        val root = FrameLayout(this)
        val canvasView = LiveBrushCanvasView(this)
        root.addView(
            canvasView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E6000000"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
        }

        fun makeToolChip(label: String, color: Int, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(10), dp(6), dp(10), dp(6))
                setOnClickListener { onClick() }
            }
        }

        toolbar.addView(makeToolChip("● أحمر", Color.parseColor("#FF2A3B")) { canvasView.setBrushColor(Color.parseColor("#FF2A3B")) })
        toolbar.addView(makeToolChip("● سماوي", Color.parseColor("#00E5FF")) { canvasView.setBrushColor(Color.parseColor("#00E5FF")) })
        toolbar.addView(makeToolChip("تراجع", Color.WHITE) { canvasView.undo() })
        toolbar.addView(makeToolChip("مسح", Color.LTGRAY) { canvasView.clearAll() })
        toolbar.addView(makeToolChip("إغلاق ✕", Color.parseColor("#FF6E6E")) { closeBrushOverlay() })

        val tbParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply {
            bottomMargin = dp(48)
        }
        root.addView(toolbar, tbParams)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        runCatching {
            wm.addView(root, params)
            brushRoot = root
        }
    }

    private fun closeBrushOverlay() {
        brushRoot?.let { runCatching { wm.removeView(it) } }
        brushRoot = null
    }

    private class LiveBrushCanvasView(context: Context) : View(context) {
        private val strokes = mutableListOf<Pair<Path, Paint>>()
        private var currentPath: Path? = null
        private var activeColor = Color.parseColor("#FF2A3B")

        private fun createPaint(color: Int): Paint = Paint().apply {
            this.color = color
            isAntiAlias = true
            strokeWidth = 9f
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        fun setBrushColor(color: Int) {
            activeColor = color
        }

        fun undo() {
            if (strokes.isNotEmpty()) {
                strokes.removeAt(strokes.lastIndex)
                invalidate()
            }
        }

        fun clearAll() {
            strokes.clear()
            invalidate()
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    val path = Path().apply { moveTo(event.x, event.y) }
                    currentPath = path
                    strokes.add(Pair(path, createPaint(activeColor)))
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    currentPath?.lineTo(event.x, event.y)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    currentPath = null
                    return true
                }
            }
            return super.onTouchEvent(event)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            for ((path, paint) in strokes) {
                canvas.drawPath(path, paint)
            }
        }
    }

    private fun createChannel() {
        val ch = NotificationChannel(
            CHANNEL_ID,
            "القائمة الجانبية والكبسولة",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            setShowBadge(false)
        }
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
    }

    private fun buildOverlayNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this,
            303,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_record)
            .setContentTitle("APEX REC — الأدوات العائمة نشطة")
            .setContentText("القائمة الجانبية أو الكبسولة جاهزة للتحكم السريع")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removeEdgeHandle()
        closeEdgeMenu()
        removeDynamicPill()
        closeBrushOverlay()
        scope.cancel()
        super.onDestroy()
    }
}
