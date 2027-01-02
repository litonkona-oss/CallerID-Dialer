package com.nazmultech.callerid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.telecom.Call
import android.telecom.InCallService
import androidx.core.app.NotificationCompat

class MyInCallService : InCallService() {

    companion object {
        private const val CHANNEL_ID = "caller_fullscreen_channel_v2"
        private const val NOTIF_ID = 7001
        var activeCall: Call? = null
            private set

        private var activeRingtone: Ringtone? = null
        private var activeVibrator: Vibrator? = null

        fun stopRinging() {
            try {
                activeRingtone?.stop()
            } catch (_: Exception) {
            }
            activeRingtone = null

            try {
                activeVibrator?.cancel()
            } catch (_: Exception) {
            }
            activeVibrator = null
        }
    }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            when (state) {
                Call.STATE_RINGING -> {
                    startRingingIfNeeded()
                    bringCallScreenToFront(call)
                }
                Call.STATE_ACTIVE,
                Call.STATE_HOLDING -> {
                    stopRinging()
                    bringCallScreenToFront(call)
                }
                Call.STATE_DISCONNECTED -> {
                    stopRinging()
                    cancelCallNotification()
                    if (activeCall == call) {
                        activeCall = null
                    }
                }
                else -> {
                    bringCallScreenToFront(call)
                }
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

        if (call.state == Call.STATE_RINGING) {
            startRingingIfNeeded()
        }
        bringCallScreenToFront(call)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callCallback)
        stopRinging()
        if (activeCall == call) {
            activeCall = null
        }
        cancelCallNotification()
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }

    private fun startRingingIfNeeded() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (am.ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return
            }

            if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                if (activeRingtone == null) {
                    val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    if (uri != null) {
                        val rt = RingtoneManager.getRingtone(applicationContext, uri)
                        if (rt != null) {
                            rt.audioAttributes = AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                rt.isLooping = true
                            }
                            activeRingtone = rt
                        }
                    }
                }
                if (activeRingtone?.isPlaying != true) {
                    activeRingtone?.play()
                }
            }

            val vib = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            if (vib != null && vib.hasVibrator() && activeVibrator == null) {
                activeVibrator = vib
                val pattern = longArrayOf(0, 600, 800, 600, 800)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vib.vibrate(pattern, 0)
                }
            }
        } catch (_: Exception) {
        }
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
            .setSound(null) // Ringtone is handled directly by RingtoneManager so it loops cleanly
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
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
    }
}
