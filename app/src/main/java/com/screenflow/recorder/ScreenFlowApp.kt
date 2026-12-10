package com.screenflow.recorder

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class ScreenFlowApp : Application() {

    override fun onCreate() {
        super.onCreate()
        createRecordingNotificationChannel()
    }

    private fun createRecordingNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_RECORDING,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_RECORDING = "screenflow_recording_channel"
    }
}
