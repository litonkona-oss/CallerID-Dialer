package com.nazmultech.callerid

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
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

    private var isMuted = false
    private var isSpeaker = false
    private var isHeld = false
    private var isRecording = false
    private var mediaRecorder: MediaRecorder? = null
    private var recordingFilePath: String = ""

    private var wakeLock: PowerManager.WakeLock? = null
    private var captionAnimator: ObjectAnimator? = null
    private lateinit var captionView: TextView
    private lateinit var timerView: TextView
    private lateinit var answerBtn: Button
    private lateinit var recordBtn: Button

    private val timerHandler = Handler(Looper.getMainLooper())
    private var callStartTimeMs = 0L
    private var isTimerRunning = false

    private val timerRunnable = object : Runnable {
        override fun run() {
            if (!isTimerRunning) return
            val elapsedSec = ((System.currentTimeMillis() - callStartTimeMs) / 1000L).coerceAtLeast(0L)
            val mins = elapsedSec / 60L
            val secs = elapsedSec % 60L
            timerView.text = String.format(Locale.getDefault(), "%02d:%02d", mins, secs)
            timerHandler.postDelayed(this, 1000L)
        }
    }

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
        val photoUrl = AvatarLoader.resolveUrl(intent.getStringExtra("caller_photo"))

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
            setPadding(0, 0, 0, 8)
        }

        timerView = TextView(this).apply {
            text = "00:00"
            textSize = 22f
            setTextColor(Color.parseColor("#F8FAFC"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 18)
        }

        val (avatarFrame, avatarImage) = AvatarLoader.create3DFrame(this, sizePx = 280, accentHex = "#38BDF8")
        AvatarLoader.loadInto(this, photoUrl, avatarImage)
        avatarFrame.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(photoUrl)))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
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
            setPadding(0, 8, 0, 32)
        }

        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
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

        recordBtn = Button(this).apply {
            text = "Record"
            setBackgroundColor(Color.parseColor("#475569"))
            setTextColor(Color.WHITE)
            setOnClickListener { toggleCallRecording(number) }
        }

        controlsRow.addView(muteBtn)
        controlsRow.addView(speakerBtn)
        controlsRow.addView(holdBtn)
        controlsRow.addView(recordBtn)

        answerBtn = Button(this).apply {
            text = "Answer"
            setBackgroundColor(Color.parseColor("#16A34A"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                MyInCallService.stopRingtone()
                MyInCallService.currentCall?.answer(0)
                markConnectedUi()
            }
        }

        val hangupBtn = Button(this).apply {
            text = "Reject / End"
            setBackgroundColor(Color.parseColor("#DC2626"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                MyInCallService.stopRingtone()
                stopCallRecording(showToast = false)
                stopCallTimer()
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
        root.addView(timerView)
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
                    stopCallRecording(showToast = false)
                    stopCallTimer()
                    releaseWakeLock()
                    finish()
                } else {
                    applyCallCaption(call)
                }
            }
        }
    }

    private fun markConnectedUi() {
        answerBtn.text = "Connected"
        answerBtn.setBackgroundColor(Color.parseColor("#2563EB"))
        startCallTimer()
    }

    private fun startCallTimer() {
        if (isTimerRunning) return
        callStartTimeMs = System.currentTimeMillis()
        isTimerRunning = true
        timerHandler.post(timerRunnable)
    }

    private fun stopCallTimer() {
        isTimerRunning = false
        timerHandler.removeCallbacks(timerRunnable)
    }

    private fun toggleCallRecording(number: String) {
        if (isRecording) {
            stopCallRecording(showToast = true)
            return
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, "Grant Microphone permission first", Toast.LENGTH_SHORT).show()
            return
        }

        try {
            val baseDir = getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: filesDir
            val recDir = File(baseDir, "CallRecordings").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val cleanNum = number.replace(Regex("[^0-9+]"), "").ifEmpty { "call" }
            val outFile = File(recDir, "rec_${cleanNum}_$stamp.m4a")
            recordingFilePath = outFile.absolutePath

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setOutputFile(recordingFilePath)
                prepare()
                start()
            }

            mediaRecorder = recorder
            isRecording = true
            recordBtn.text = "Stop Rec"
            recordBtn.setBackgroundColor(Color.parseColor("#DC2626"))
            Toast.makeText(this, "Recording started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Record failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopCallRecording(showToast: Boolean) {
        if (!isRecording && mediaRecorder == null) return
        try {
            mediaRecorder?.stop()
        } catch (_: Exception) {
        } finally {
            try {
                mediaRecorder?.release()
            } catch (_: Exception) {
            }
            mediaRecorder = null
            isRecording = false
            recordBtn.text = "Record"
            recordBtn.setBackgroundColor(Color.parseColor("#475569"))
            if (showToast && recordingFilePath.isNotEmpty()) {
                Toast.makeText(this, "Saved: $recordingFilePath", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun applyCallCaption(call: Call?) {
        val (label, colorHex) = when (call?.state) {
            Call.STATE_RINGING -> "◀ INCOMING CALL..." to "#22C55E"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "▶ OUTGOING CALL..." to "#38BDF8"
            Call.STATE_ACTIVE -> {
                markConnectedUi()
                "● CONNECTED" to "#A78BFA"
            }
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
        stopCallRecording(showToast = false)
        stopCallTimer()
        releaseWakeLock()
        super.onDestroy()
    }
}
