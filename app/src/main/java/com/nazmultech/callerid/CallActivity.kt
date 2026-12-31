package com.nazmultech.callerid

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class CallActivity : AppCompatActivity() {

    private var isMuted = false
    private var isSpeaker = false
    private var isHeld = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var captionAnimator: ObjectAnimator? = null
    private lateinit var captionView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )

        acquireScreenWakeLock()

        val name = intent.getStringExtra("caller_name") ?: "Unknown Caller"
        val number = intent.getStringExtra("caller_number") ?: ""
        val photoUrl = intent.getStringExtra("caller_photo") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#090D16"), Color.parseColor("#1E293B"))
            )
            setPadding(40, 48, 40, 48)
        }

        captionView = TextView(this).apply {
            text = "CALLING..."
            textSize = 18f
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }

        val (avatarFrame, avatarImage) = AvatarLoader.create3DFrame(this, sizePx = 280, accentHex = "#38BDF8")
        AvatarLoader.loadInto(this, photoUrl, avatarImage)
        avatarFrame.setOnClickListener {
            val shownUrl = if (photoUrl.isBlank()) "(No URL saved)" else photoUrl
            AlertDialog.Builder(this)
                .setTitle(name)
                .setMessage(shownUrl)
                .setPositiveButton("Close", null)
                .show()
        }

        val nameView = TextView(this).apply {
            text = name
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 0)
        }

        val numView = TextView(this).apply {
            text = number
            textSize = 19f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 40)
        }

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val muteBtn = Button(this).apply {
            text = "Mute"
            setOnClickListener {
                isMuted = !isMuted
                MyInCallService.instance?.setMuted(isMuted)
                text = if (isMuted) "Unmute" else "Mute"
            }
        }

        val speakerBtn = Button(this).apply {
            text = "Speaker"
            setOnClickListener {
                isSpeaker = !isSpeaker
                val route = if (isSpeaker) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_EARPIECE
                MyInCallService.instance?.setAudioRoute(route)
                text = if (isSpeaker) "Earpiece" else "Speaker"
            }
        }

        val holdBtn = Button(this).apply {
            text = "Hold"
            setOnClickListener {
                val call = MyInCallService.currentCall ?: return@setOnClickListener
                if (!isHeld) {
                    call.hold()
                    isHeld = true
                    text = "Unhold"
                } else {
                    call.unhold()
                    isHeld = false
                    text = "Hold"
                }
            }
        }

        controlsRow.addView(muteBtn)
        controlsRow.addView(speakerBtn)
        controlsRow.addView(holdBtn)

        val answerBtn = Button(this).apply {
            text = "Answer"
            setBackgroundColor(Color.parseColor("#16A34A"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                MyInCallService.stopRingtone()
                MyInCallService.currentCall?.answer(0)
            }
        }

        val hangupBtn = Button(this).apply {
            text = "Reject / End"
            setBackgroundColor(Color.parseColor("#DC2626"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                MyInCallService.stopRingtone()
                val call = MyInCallService.currentCall
                if (call?.state == Call.STATE_RINGING) {
                    call.reject(false, null)
                } else {
                    call?.disconnect()
                }
                releaseWakeLock()
                finish()
            }
        }

        root.addView(captionView)
        root.addView(avatarFrame)
        root.addView(nameView)
        root.addView(numView)
        root.addView(controlsRow)
        root.addView(answerBtn)
        root.addView(hangupBtn)
        setContentView(root)

        applyCallCaption(MyInCallService.currentCall)

        MyInCallService.onCallStateChanged = { call ->
            runOnUiThread {
                if (call == null || call.state == Call.STATE_DISCONNECTED) {
                    MyInCallService.stopRingtone()
                    releaseWakeLock()
                    finish()
                } else {
                    applyCallCaption(call)
                }
            }
        }
    }

    private fun applyCallCaption(call: Call?) {
        val (label, colorHex) = when (call?.state) {
            Call.STATE_RINGING -> "◀ INCOMING CALL..." to "#22C55E"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "▶ OUTGOING CALL..." to "#38BDF8"
            Call.STATE_ACTIVE -> "● CONNECTED" to "#A78BFA"
            Call.STATE_HOLDING -> "❚❚ ON HOLD" to "#F59E0B"
            Call.STATE_DISCONNECTED -> "✕ CALL ENDED" to "#EF4444"
            else -> "▶ CALLING..." to "#38BDF8"
        }

        captionView.text = label
        captionView.setTextColor(Color.parseColor(colorHex))

        captionAnimator?.cancel()
        captionAnimator = ObjectAnimator.ofFloat(captionView, "alpha", 0.25f, 1.0f).apply {
            duration = 650
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun acquireScreenWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                    PowerManager.ACQUIRE_CAUSES_WAKEUP or
                    PowerManager.ON_AFTER_RELEASE,
                "CallerID:IncomingWakeLock"
            )
            wl.acquire(25_000L)
            wakeLock = wl
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }
    }

    override fun onDestroy() {
        captionAnimator?.cancel()
        releaseWakeLock()
        super.onDestroy()
    }
}
