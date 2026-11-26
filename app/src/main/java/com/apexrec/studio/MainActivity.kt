package com.apexrec.studio

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.apexrec.studio.data.AudioMode
import com.apexrec.studio.data.SettingsRepository
import com.apexrec.studio.engine.RecordingStateHolder
import com.apexrec.studio.engine.ScreenRecordService
import com.apexrec.studio.overlay.EdgePanelService
import com.apexrec.studio.tile.RecordTileService
import com.apexrec.studio.ui.ApexStudioScreen
import com.apexrec.studio.ui.theme.ApexRecTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var repo: SettingsRepository
    private var galleryRefreshTick by mutableIntStateOf(0)

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenRecordService.startRecording(applicationContext, result.resultCode, result.data!!)
        } else {
            Toast.makeText(this, "لم يتم منح إذن تصوير الشاشة", Toast.LENGTH_SHORT).show()
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        galleryRefreshTick++
    }

    private val trashLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            Toast.makeText(this, "تم النقل إلى سلة المهملات", Toast.LENGTH_SHORT).show()
            galleryRefreshTick++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repo = SettingsRepository(applicationContext)

        requestBasePermissionsIfNeeded()

        setContent {
            val settings by repo.settingsFlow.collectAsState(initial = com.apexrec.studio.data.ApexSettings())
            val recState by RecordingStateHolder.state.collectAsState()

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ApexRecTheme(settings = settings) {
                    ApexStudioScreen(
                        settings = settings,
                        recState = recState,
                        galleryRefreshTick = galleryRefreshTick,
                        onUpdateSettings = { transform ->
                            lifecycleScope.launch {
                                repo.update(transform)
                                val latest = repo.getSnapshot()
                                EdgePanelService.syncOverlayService(
                                    applicationContext,
                                    latest.edgePanelEnabled || latest.dynamicPillEnabled
                                )
                            }
                        },
                        onApplyPreset = { presetId ->
                            lifecycleScope.launch { repo.applyPreset(presetId) }
                        },
                        onStartOrStopRecording = {
                            if (recState.isRecording) {
                                ScreenRecordService.stopRecording(applicationContext)
                                galleryRefreshTick++
                            } else {
                                launchScreenCaptureFlow()
                            }
                        },
                        onTogglePause = {
                            ScreenRecordService.togglePause(applicationContext)
                        },
                        onRequestOverlayPermission = { openOverlayPermissionSettings() },
                        onRequestAddQuickTile = { requestQuickSettingsTile() },
                        onOpenAccessibilitySettings = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        onRequestDndPermission = { openDndSettings() },
                        onRequestBatteryExemption = { requestBatteryOptimizationExemption() },
                        onTrashVideo = { uri -> requestTrashVideo(uri) },
                        onRefreshGallery = { galleryRefreshTick++ }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        galleryRefreshTick++
        lifecycleScope.launch {
            val s = repo.getSnapshot()
            if (s.edgePanelEnabled || s.dynamicPillEnabled) {
                EdgePanelService.syncOverlayService(applicationContext, true)
            }
        }
    }

    private fun requestBasePermissionsIfNeeded() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun launchScreenCaptureFlow() {
        lifecycleScope.launch {
            val s = repo.getSnapshot()
            if (s.audioMode != AudioMode.MUTE &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                Toast.makeText(this@MainActivity, "يرجى الموافقة على إذن الصوت ثم الضغط مرة أخرى", Toast.LENGTH_SHORT).show()
                return@launch
            }

            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val config = if (s.singleAppCapture) {
                    MediaProjectionConfig.createConfigForUserChoice()
                } else {
                    MediaProjectionConfig.createConfigForDefaultDisplay()
                }
                mpm.createScreenCaptureIntent(config)
            } else {
                mpm.createScreenCaptureIntent()
            }
            screenCaptureLauncher.launch(captureIntent)
        }
    }

    private fun openOverlayPermissionSettings() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    private fun openDndSettings() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { startActivity(intent) }
        } else {
            Toast.makeText(this, "التطبيق مستثنى بالفعل من قيود البطارية", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestQuickSettingsTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sbm = getSystemService(StatusBarManager::class.java)
            val component = ComponentName(this, RecordTileService::class.java)
            sbm.requestAddTileService(
                component,
                getString(R.string.tile_label),
                Icon.createWithResource(this, R.drawable.ic_tile_record),
                mainExecutor
            ) { result ->
                val msg = when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "تمت إضافة زر التسجيل إلى ستارة الإشعارات بنجاح!"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "زر التسجيل مضاف بالفعل في ستارة الإشعارات"
                    else -> "اسحب الستارة وأضف (تسجيل الشاشة — APEX REC) من زر التعديل"
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(
                this,
                "اسحب ستارة الإشعارات للأسفل -> تعديل الأزرار -> اسحب زر (تسجيل الشاشة)",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun requestTrashVideo(uri: Uri) {
        runCatching {
            val pi = MediaStore.createTrashRequest(contentResolver, listOf(uri), true)
            trashLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        }.onFailure {
            Toast.makeText(this, "تعذر نقل الفيديو لسلة المهملات", Toast.LENGTH_SHORT).show()
        }
    }
}
