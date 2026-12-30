package com.nazmultech.callerid

import android.graphics.Color
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class CallActivity : AppCompatActivity() {

    private var isMuted = false
    private var isSpeaker = false
    private var isHeld = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        val name = intent.getStringExtra("caller_name") ?: "Unknown Caller"
        val number = intent.getStringExtra("caller_number") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#111827"))
            setPadding(48, 48, 48, 48)
        }

        val nameView = TextView(this).apply {
            text = name
            textSize = 32f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        val numView = TextView(this).apply {
            text = number
            textSize = 20f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 48)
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
            setOnClickListener { MyInCallService.currentCall?.answer(0) }
        }

        val hangupBtn = Button(this).apply {
            text = "Reject / End"
            setBackgroundColor(Color.parseColor("#DC2626"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val call = MyInCallService.currentCall
                if (call?.state == Call.STATE_RINGING) {
                    call.reject(false, null)
                } else {
                    call?.disconnect()
                }
                finish()
            }
        }

        root.addView(nameView)
        root.addView(numView)
        root.addView(controlsRow)
        root.addView(answerBtn)
        root.addView(hangupBtn)
        setContentView(root)

        MyInCallService.onCallStateChanged = { call ->
            if (call == null || call.state == Call.STATE_DISCONNECTED) {
                runOnUiThread { finish() }
            }
        }
    }
}
