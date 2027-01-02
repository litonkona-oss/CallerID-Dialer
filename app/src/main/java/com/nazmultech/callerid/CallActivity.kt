package com.nazmultech.callerid

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallActivity : AppCompatActivity() {

    private lateinit var statusBadge: TextView
    private lateinit var timerText: TextView
    private lateinit var nameText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var numberText: TextView
    private lateinit var avatarView: ImageView

    private lateinit var answerBtn: Button
    private lateinit var muteBtn: Button
    private lateinit var speakerBtn: Button
    private lateinit var holdBtn: Button
    private lateinit var recordBtn: Button

    private var isMuted = false
    private var isSpeaker = false
    private var isOnHold = false
    private var isConnected = false
    private var isRecording = false
    private var recorder: MediaRecorder? = null
    private var recordingFilePath: String? = null

    private var elapsedSec = 0
    private val timerHandler = Handler(Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            if (isConnected) {
                elapsedSec++
                timerText.text = String.format(Locale.US, "%02d:%02d", elapsedSec / 60, elapsedSec % 60)
            }
            timerHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyForegroundWindowFlags()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(32, 56, 32, 42)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#0F172A"), Color.parseColor("#312E81"), Color.parseColor("#090D16"))
            )
        }

        statusBadge = TextView(this).apply {
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(28, 10, 28, 10)
            background = makePillBg("#16A34A")
        }

        timerText = TextView(this).apply {
            text = "00:00"
            textSize = 18f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, 10, 0, 20)
        }

        val (frame, img) = AvatarLoader.create3DFrame(this, sizePx = 220, accentHex = "#38BDF8")
        avatarView = img

        nameText = TextView(this).apply {
            textSize = 26f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 22, 0, 4)
        }

        subtitleText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
        }

        numberText = TextView(this).apply {
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#93C5FD"))
            gravity = Gravity.CENTER
            setPadding(0, 6, 0, 28)
        }

        val togglesRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        muteBtn = makeCallBtn("Mute", "#334155").apply { setOnClickListener { toggleMute() } }
        speakerBtn = makeCallBtn("Speaker", "#334155").apply { setOnClickListener { toggleSpeaker() } }
        holdBtn = makeCallBtn("Hold", "#334155").apply { setOnClickListener { toggleHold() } }
        togglesRow1.addView(muteBtn)
        togglesRow1.addView(speakerBtn)
        togglesRow1.addView(holdBtn)

        val togglesRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 14, 0, 26)
        }
        recordBtn = makeCallBtn("Record", "#D97706").apply { setOnClickListener { toggleRecording() } }
        togglesRow2.addView(recordBtn)

        val primaryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        answerBtn = makeCallBtn("Answer", "#16A34A").apply { setOnClickListener { answerCall() } }
        val rejectBtn = makeCallBtn("Reject / End", "#DC2626").apply { setOnClickListener { endOrRejectCall() } }
        primaryRow.addView(answerBtn)
        primaryRow.addView(rejectBtn)

        root.addView(statusBadge)
        root.addView(timerText)
        root.addView(frame)
        root.addView(nameText)
        root.addView(subtitleText)
        root.addView(numberText)
        root.addView(togglesRow1)
        root.addView(togglesRow2)
        root.addView(primaryRow)
        setContentView(root)

        bindIntentData(intent)
        timerHandler.post(timerRunnable)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyForegroundWindowFlags()
        bindIntentData(intent)
    }

    private fun applyForegroundWindowFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val kgm = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            kgm.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun bindIntentData(intent: Intent) {
        val number = intent.getStringExtra("phone_number").orEmpty()
        val isIncoming = intent.getBooleanExtra("is_incoming", false)
        val state = intent.getIntExtra("call_state", Call.STATE_RINGING)

        val entry = CallerDb.lookup(this, number)
        val parts = (entry?.name ?: "").split(",", limit = 2)
        nameText.text = parts[0].trim().ifEmpty { number.ifBlank { "Unknown Caller" } }
        subtitleText.text = if (parts.size > 1) parts[1].trim() else ""
        numberText.text = number

        val photoUrl = AvatarLoader.resolveUrl(entry?.photoUrl)
        AvatarLoader.loadInto(this, photoUrl, avatarView)

        isConnected = state == Call.STATE_ACTIVE
        if (isConnected) {
            MyInCallService.stopRinging()
            statusBadge.text = "CONNECTED"
            statusBadge.background = makePillBg("#2563EB")
            answerBtn.text = "Connected"
            answerBtn.background = makePillBg("#2563EB")
        } else if (isIncoming) {
            statusBadge.text = "INCOMING CALL"
            statusBadge.background = makePillBg("#16A34A")
            answerBtn.text = "Answer"
            answerBtn.background = makePillBg("#16A34A")
        } else {
            MyInCallService.stopRinging()
            statusBadge.text = "OUTGOING CALL"
            statusBadge.background = makePillBg("#0284C7")
            answerBtn.text = "Connected"
            answerBtn.background = makePillBg("#2563EB")
        }
    }

    private fun answerCall() {
        MyInCallService.stopRinging()
        val call = MyInCallService.activeCall
        try {
            call?.answer(VideoProfile.STATE_AUDIO_ONLY)
        } catch (_: Exception) {
        }
        isConnected = true
        statusBadge.text = "CONNECTED"
        statusBadge.background = makePillBg("#2563EB")
        answerBtn.text = "Connected"
        answerBtn.background = makePillBg("#2563EB")
    }

    private fun endOrRejectCall() {
        MyInCallService.stopRinging()
        stopRecordingIfActive()
        val call = MyInCallService.activeCall
        try {
            if (call?.state == Call.STATE_RINGING) {
                call.reject(false, null)
            } else {
                call?.disconnect()
            }
        } catch (_: Exception) {
        }
        finish()
    }

    private fun toggleMute() {
        isMuted = !isMuted
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.isMicrophoneMute = isMuted
        muteBtn.text = if (isMuted) "Unmute" else "Mute"
    }

    private fun toggleSpeaker() {
        isSpeaker = !isSpeaker
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = isSpeaker
        speakerBtn.text = if (isSpeaker) "Earpiece" else "Speaker"
    }

    private fun toggleHold() {
        val call = MyInCallService.activeCall
        isOnHold = !isOnHold
        try {
            if (isOnHold) call?.hold() else call?.unhold()
        } catch (_: Exception) {
        }
        holdBtn.text = if (isOnHold) "Unhold" else "Hold"
    }

    private fun toggleRecording() {
        if (isRecording) {
            stopRecordingIfActive()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Microphone permission required", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val baseDir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
            val dir = File(baseDir, "CallRecordings").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val outFile = File(dir, "call_$stamp.m4a")

            @Suppress("DEPRECATION")
            recorder = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            recordingFilePath = outFile.absolutePath
            isRecording = true
            recordBtn.text = "Stop Rec"
            recordBtn.background = makePillBg("#DC2626")
            Toast.makeText(this, "Recording started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Record failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopRecordingIfActive() {
        if (!isRecording) return
        try {
            recorder?.stop()
        } catch (_: Exception) {
        }
        try {
            recorder?.release()
        } catch (_: Exception) {
        }
        recorder = null
        isRecording = false
        recordBtn.text = "Record"
        recordBtn.background = makePillBg("#D97706")
        recordingFilePath?.let {
            Toast.makeText(this, "Saved: $it", Toast.LENGTH_LONG).show()
        }
        recordingFilePath = null
    }

    private fun makePillBg(hex: String): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(hex))
        cornerRadius = 999f
    }

    private fun makeCallBtn(label: String, hex: String): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = makePillBg(hex)
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = 8
        }
    }

    override fun onDestroy() {
        timerHandler.removeCallbacks(timerRunnable)
        MyInCallService.stopRinging()
        stopRecordingIfActive()
        super.onDestroy()
    }
}
