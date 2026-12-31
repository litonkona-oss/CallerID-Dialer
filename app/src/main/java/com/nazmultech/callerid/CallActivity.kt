package com.nazmultech.callerid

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

class MyInCallService : InCallService() {

    companion object {
        var instance: MyInCallService? = null
        var currentCall: Call? = null
        var onCallStateChanged: ((Call?) -> Unit)? = null

        fun stopRingtone() {
            instance?.stopIncomingRingtone()
        }
    }

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            handleCallState(call, state)
            onCallStateChanged?.invoke(call)
            if (state == Call.STATE_DISCONNECTED) {
                stopIncomingRingtone()
                currentCall = null
                onCallStateChanged?.invoke(null)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    override fun onDestroy() {
        stopIncomingRingtone()
        super.onDestroy()
        if (instance == this) {
            instance = null
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        currentCall = call
        call.registerCallback(callback)

        handleCallState(call, call.state)

        val number = call.details.handle?.schemeSpecificPart ?: "Unknown"
        val entry = CallerDb.lookup(this, number)
        val matchedName = entry?.name ?: "Unknown Caller"
        val photoUrl = entry?.photoUrl ?: ""

        val intent = Intent(this, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("caller_number", number)
            putExtra("caller_name", matchedName)
            putExtra("caller_photo", photoUrl)
        }
        startActivity(intent)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callback)
        stopIncomingRingtone()
        if (currentCall == call) {
            currentCall = null
            onCallStateChanged?.invoke(null)
        }
    }

    private fun handleCallState(call: Call, state: Int) {
        if (state == Call.STATE_RINGING) {
            startIncomingRingtone()
        } else {
            stopIncomingRingtone()
        }
    }

    private fun startIncomingRingtone() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT) return

        try {
            if (ringtone == null) {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        isLooping = true
                    }
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                }
            }
            if (ringtone?.isPlaying != true) {
                ringtone?.play()
            }
        } catch (_: Exception) {
        }

        if (audioManager.ringerMode == AudioManager.RINGER_MODE_VIBRATE ||
            audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL
        ) {
            try {
                val pattern = longArrayOf(0, 700, 500)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(pattern, 0)
                }
            } catch (_: Exception) {
            }
        }
    }

    fun stopIncomingRingtone() {
        try {
            if (ringtone?.isPlaying == true) {
                ringtone?.stop()
            }
        } catch (_: Exception) {
        } finally {
            ringtone = null
        }

        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
    }
}
