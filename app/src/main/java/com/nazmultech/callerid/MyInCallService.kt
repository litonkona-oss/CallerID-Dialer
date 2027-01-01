package com.nazmultech.callerid

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.InCallService
import androidx.core.app.NotificationCompat

class MyInCallService : InCallService() {

    companion object {
        private const val CHANNEL_ID = "caller_fullscreen_channel"
        private const val NOTIF_ID = 7001
        var activeCall: Call? = null
            private set
    }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state == Call.STATE_DISCONNECTED) {
                cancelCallNotification()
                if (activeCall == call) {
                    activeCall = null
                }
            } else {
                bringCallScreenToFront(call)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureCallChannel()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        activeCall = call
        call.registerCallback(callCallback)
        bringCallScreenToFront(call)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callCallback)
        if (activeCall == call) {
            activeCall = null
        }
        cancelCallNotification()
    }

    private fun bringCallScreenToFront(call: Call) {
        val number = call.details?.handle?.schemeSpecificPart.orEmpty()
        val isIncoming = call.state == Call.STATE_RINGING

        val intent = Intent(this, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            putExtra("phone_number", number)
            putExtra("is_incoming", isIncoming)
            putExtra("call_state", call.state)
        }

        try {
            startActivity(intent)
        } catch (_: Exception) {
        }

        val fullScreenPendingIntent = PendingIntent.getActivity(
            this,
            NOTIF_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val entry = CallerDb.lookup(this, number)
        val titleText = if (isIncoming) {
            "Incoming Call • ${entry?.name ?: number.ifBlank { "Unknown" }}"
        } else {
            "Active Call • ${entry?.name ?: number.ifBlank { "Unknown" }}"
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(titleText)
            .setContentText(number.ifBlank { "Hidden number" })
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .setOngoing(true)
            .build()

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, notification)
    }

    private fun cancelCallNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID)
    }

    private fun ensureCallChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Incoming & Active Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen alert for incoming and active calls"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }
}
