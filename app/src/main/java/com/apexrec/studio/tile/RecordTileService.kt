package com.apexrec.studio.tile

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.apexrec.studio.engine.RecordingStateHolder
import com.apexrec.studio.engine.ScreenRecordService
import com.apexrec.studio.ui.QuickCaptureActivity

class RecordTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileState()
    }

    override fun onClick() {
        super.onClick()
        val isRec = RecordingStateHolder.state.value.isRecording
        if (isRec) {
            ScreenRecordService.stopRecording(applicationContext)
            syncTileState()
        } else {
            val intent = Intent(applicationContext, QuickCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    202,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun syncTileState() {
        val tile = qsTile ?: return
        val state = RecordingStateHolder.state.value
        tile.label = if (state.isRecording) "إيقاف التسجيل" else "تسجيل الشاشة"
        tile.subtitle = if (state.isRecording) {
            RecordingStateHolder.formatDuration(state.elapsedSeconds)
        } else {
            "APEX REC"
        }
        tile.state = if (state.isRecording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
