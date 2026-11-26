package com.apexrec.studio.engine

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.apexrec.studio.MainActivity
import com.apexrec.studio.R
import com.apexrec.studio.data.ApexSettings
import com.apexrec.studio.data.AudioMode
import com.apexrec.studio.data.SettingsRepository
import com.apexrec.studio.tile.RecordTileService
import com.apexrec.studio.triggers.TriggerSensorsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ScreenRecordService : Service() {

    companion object {
        const val ACTION_START = "com.apexrec.studio.ACTION_START"
        const val ACTION_STOP = "com.apexrec.studio.ACTION_STOP"
        const val ACTION_TOGGLE_PAUSE = "com.apexrec.studio.ACTION_TOGGLE_PAUSE"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val CHANNEL_ID = "apex_rec_live_channel"
        private const val NOTIF_ID = 7001

        fun startRecording(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopRecording(context: Context) {
            val intent = Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun togglePause(context: Context) {
            val intent = Intent(context, ScreenRecordService::class.java).apply {
                action = ACTION_TOGGLE_PAUSE
            }
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var repo: SettingsRepository
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaProjection: MediaProjection? = null
    private var captureEngine: ProCaptureEngine? = null
    private var sensorsManager: TriggerSensorsManager? = null
    private var tickerJob: Job? = null
    private var countdownView: TextView? = null

    private var previousDndFilter: Int? = null
    private var screenOffRegistered = false
    private var batteryReceiverRegistered = false
    private var isPausedState = false
    private var elapsedSec = 0L

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                stopAllAndFinish()
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 320) ?: 320
            val tempC = tempTenths / 10f
            RecordingStateHolder.update {
                it.copy(
                    batteryTempC = tempC,
                    overheatWarning = tempC >= 44.0f
                )
            }
        }
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            mainHandler.post { stopAllAndFinish() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repo = SettingsRepository(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultData != null) {
                    scope.launch {
                        val settings = repo.getSnapshot()
                        startPipeline(resultCode, resultData, settings)
                    }
                } else {
                    stopSelf()
                }
            }
            ACTION_TOGGLE_PAUSE -> {
                if (captureEngine != null) {
                    isPausedState = !isPausedState
                    captureEngine?.setPaused(isPausedState)
                    RecordingStateHolder.update { it.copy(isPaused = isPausedState) }
                    updateNotification(isPausedState)
                }
            }
            ACTION_STOP -> stopAllAndFinish()
        }
        return START_NOT_STICKY
    }

    private suspend fun startPipeline(resultCode: Int, data: Intent, settings: ApexSettings) {
        // 1. Enter foreground IMMEDIATELY with exact dynamic FGS type to satisfy Android 14/15 strict rules
        val hasMicPerm = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (settings.audioMode != AudioMode.MUTE && hasMicPerm) {
            fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }

        ServiceCompat.startForeground(this, NOTIF_ID, buildLiveNotification(false, "جارٍ التجهيز..."), fgsType)

        // 2. Acquire MediaProjection BEFORE countdown so token never expires
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpm.getMediaProjection(resultCode, data)
        if (projection == null) {
            Toast.makeText(this, "تم إلغاء إذن التصوير", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }
        mediaProjection = projection
        projection.registerCallback(projectionCallback, mainHandler)

        // 3. Countdown overlay (if enabled)
        if (settings.countdownSeconds > 0) {
            for (sec in settings.countdownSeconds downTo 1) {
                RecordingStateHolder.update { it.copy(countdownRemaining = sec) }
                showCountdownBadge(sec, settings.accentColorLong().toInt())
                delay(1000L)
            }
            removeCountdownBadge()
            RecordingStateHolder.update { it.copy(countdownRemaining = 0) }
        }

        // 4. Screen bounds & density (Android 11+ WindowMetrics)
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bounds = wm.currentWindowMetrics.bounds
        val density = resources.displayMetrics.densityDpi

        // 5. Launch Hardware Capture Engine
        val engine = ProCaptureEngine(
            context = applicationContext,
            mediaProjection = projection,
            settings = settings,
            screenWidth = bounds.width(),
            screenHeight = bounds.height(),
            screenDensity = density,
            onStatsUpdate = { bytes ->
                RecordingStateHolder.update {
                    it.copy(estimatedSizeMb = bytes / (1024f * 1024f))
                }
            },
            onError = { msg ->
                mainHandler.post {
                    RecordingStateHolder.update { it.copy(lastError = msg) }
                    Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
                }
            }
        )

        if (!engine.start()) {
            stopAllAndFinish()
            return
        }
        captureEngine = engine

        // 6. Activate Auto DND, Sensors, Screen-off & Battery monitor
        if (settings.autoDnd) enableAutoDnd()
        if (settings.stopOnScreenOff) {
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenOffRegistered = true
        }
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        batteryReceiverRegistered = true

        if (settings.shakeToStop || settings.proximityWaveEnabled) {
            sensorsManager = TriggerSensorsManager(
                context = applicationContext,
                shakeEnabled = settings.shakeToStop,
                shakeSensitivity = settings.shakeSensitivity,
                proximityWaveEnabled = settings.proximityWaveEnabled,
                onShakeTriggered = { mainHandler.post { stopAllAndFinish() } },
                onProximityWaveTriggered = { mainHandler.post { stopAllAndFinish() } }
            ).apply { start() }
        }

        elapsedSec = 0L
        isPausedState = false
        RecordingStateHolder.update {
            it.copy(
                isRecording = true,
                isPaused = false,
                elapsedSeconds = 0L,
                estimatedSizeMb = 0f,
                activeFps = engine.activeFps,
                activeResolutionLabel = "${engine.activeWidth}×${engine.activeHeight}",
                activeOverdrive = settings.overdriveMode,
                lastError = null
            )
        }
        updateNotification(false)
        refreshQuickSettingsTile()

        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive && RecordingStateHolder.state.value.isRecording) {
                delay(1000L)
                if (!isPausedState) {
                    elapsedSec++
                    RecordingStateHolder.update { it.copy(elapsedSeconds = elapsedSec) }
                }
            }
        }
    }

    private fun showCountdownBadge(number: Int, accentColor: Int) {
        if (!Settings.canDrawOverlays(this)) return
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (countdownView == null) {
            val tv = TextView(this).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f)
                gravity = Gravity.CENTER
                val sizePx = (104 * resources.displayMetrics.density).toInt()
                width = sizePx
                height = sizePx
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#E6000000"))
                    setStroke((3 * resources.displayMetrics.density).toInt(), accentColor)
                }
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
            }
            runCatching {
                wm.addView(tv, params)
                countdownView = tv
            }
        }
        countdownView?.text = number.toString()
    }

    private fun removeCountdownBadge() {
        countdownView?.let { view ->
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            runCatching { wm.removeView(view) }
        }
        countdownView = null
    }

    private fun enableAutoDnd() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.isNotificationPolicyAccessGranted) {
            previousDndFilter = nm.currentInterruptionFilter
            runCatching {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            }
        }
    }

    private fun restoreAutoDnd() {
        val prev = previousDndFilter ?: return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.isNotificationPolicyAccessGranted) {
            runCatching { nm.setInterruptionFilter(prev) }
        }
        previousDndFilter = null
    }

    private fun stopAllAndFinish() {
        tickerJob?.cancel()
        tickerJob = null
        removeCountdownBadge()
        sensorsManager?.stop()
        sensorsManager = null

        if (screenOffRegistered) {
            runCatching { unregisterReceiver(screenOffReceiver) }
            screenOffRegistered = false
        }
        if (batteryReceiverRegistered) {
            runCatching { unregisterReceiver(batteryReceiver) }
            batteryReceiverRegistered = false
        }
        restoreAutoDnd()

        val savedUri = captureEngine?.stop()
        captureEngine = null

        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null

        RecordingStateHolder.update {
            it.copy(
                isRecording = false,
                isPaused = false,
                countdownRemaining = 0,
                lastSavedUri = savedUri ?: it.lastSavedUri
            )
        }
        refreshQuickSettingsTile()

        if (savedUri != null) {
            Toast.makeText(this, "تم حفظ الفيديو في Movies/ApexRec", Toast.LENGTH_SHORT).show()
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun refreshQuickSettingsTile() {
        runCatching {
            TileService.requestListeningState(
                applicationContext,
                ComponentName(applicationContext, RecordTileService::class.java)
            )
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "APEX REC — التسجيل النشط",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "شريط التحكم المباشر أثناء تسجيل الشاشة"
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    private fun updateNotification(paused: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val state = RecordingStateHolder.state.value
        val label = buildString {
            if (state.activeOverdrive) append("⚡ OVERDRIVE • ")
            append(if (paused) "متوقف مؤقتاً" else "جارٍ التسجيل")
            append(" (${state.activeFps} FPS)")
        }
        nm.notify(NOTIF_ID, buildLiveNotification(paused, label))
    }

    private fun buildLiveNotification(paused: Boolean, subtitle: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopPending = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenRecordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pausePending = PendingIntent.getService(
            this,
            2,
            Intent(this, ScreenRecordService::class.java).apply { action = ACTION_TOGGLE_PAUSE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_record)
            .setContentTitle("APEX REC Studio")
            .setContentText(subtitle)
            .setOngoing(true)
            .setUsesChronometer(!paused)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setColor(Color.parseColor("#FF2A3B"))
            .setContentIntent(openIntent)
            .addAction(0, if (paused) "استئناف" else "إيقاف مؤقت", pausePending)
            .addAction(0, "إيقاف وحفظ", stopPending)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (RecordingStateHolder.state.value.isRecording) {
            stopAllAndFinish()
        }
        scope.cancel()
        super.onDestroy()
    }
}
