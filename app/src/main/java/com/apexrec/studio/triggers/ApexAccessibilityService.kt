package com.apexrec.studio.triggers

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.apexrec.studio.data.SettingsRepository
import com.apexrec.studio.engine.RecordingStateHolder
import com.apexrec.studio.engine.ScreenRecordService
import com.apexrec.studio.ui.QuickCaptureActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ApexAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var repo: SettingsRepository
    @Volatile
    private var volumeComboEnabled = false

    private var volUpPressedAt = 0L
    private var volDownPressedAt = 0L
    private var lastTriggerAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        repo = SettingsRepository(applicationContext)
        scope.launch {
            repo.settingsFlow.collect { s ->
                volumeComboEnabled = s.volumeComboEnabled
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!volumeComboEnabled) return false

        val now = System.currentTimeMillis()
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> volUpPressedAt = now
                KeyEvent.KEYCODE_VOLUME_DOWN -> volDownPressedAt = now
            }

            // Detect Volume Up + Volume Down pressed together within 350ms
            if (volUpPressedAt > 0 && volDownPressedAt > 0 &&
                kotlin.math.abs(volUpPressedAt - volDownPressedAt) <= 350L &&
                now - lastTriggerAt > 1800L
            ) {
                lastTriggerAt = now
                volUpPressedAt = 0L
                volDownPressedAt = 0L
                toggleRecordingFromShortcut()
                return true
            }
        }
        return false
    }

    private fun toggleRecordingFromShortcut() {
        if (RecordingStateHolder.state.value.isRecording) {
            ScreenRecordService.stopRecording(applicationContext)
        } else {
            val intent = Intent(applicationContext, QuickCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
