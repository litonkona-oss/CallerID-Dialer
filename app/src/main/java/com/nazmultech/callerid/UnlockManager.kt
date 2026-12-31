package com.nazmultech.callerid

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.floor
import kotlin.math.pow
import kotlin.random.Random

object UnlockManager {
    private const val PREFS_NAME = "caller_id_prefs"
    private const val KEY_UNLOCK_ID = "nazmul_caller_id_unlock"
    private const val UNLOCKED_SENTINEL = 49
    private const val BKASH_NUMBER = "01717141907"

    fun getOrCreateAppId(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_UNLOCK_ID)) {
            val randomId = Random.nextInt(1000, 10001)
            prefs.edit().putInt(KEY_UNLOCK_ID, randomId).apply()
            return randomId
        }
        return prefs.getInt(KEY_UNLOCK_ID, 1000)
    }

    fun isUnlocked(context: Context): Boolean {
        val value = getOrCreateAppId(context)
        return value < 99
    }

    fun computeExpectedKey(appId: Int): Long {
        val base = (appId - 123).coerceAtLeast(0).toDouble() * 45.0
        return floor(base.pow(1.01)).toLong()
    }

    fun computeExpectedKeyBig(appId: Int): BigDecimal {
        val base = (appId - 123).coerceAtLeast(0).toDouble() * 45.0
        val powered = base.pow(1.01)
        return BigDecimal.valueOf(powered).setScale(0, RoundingMode.FLOOR)
    }

    fun markUnlocked(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_UNLOCK_ID, UNLOCKED_SENTINEL).apply()
    }

    fun verifyAndShowLockIfNeeded(
        activity: androidx.appcompat.app.AppCompatActivity,
        onUnlocked: () -> Unit
    ) {
        val currentValue = getOrCreateAppId(activity)
        if (currentValue < 99) {
            onUnlocked()
            return
        }

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 28, 36, 16)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                cornerRadius = 24f
            }
        }

        val headerView = TextView(activity).apply {
            text = "You App ID is : $currentValue\nGive Unlock key."
            textSize = 16f
            setTextColor(Color.parseColor("#F8FAFC"))
            setPadding(0, 0, 0, 18)
        }

        val keyInput = EditText(activity).apply {
            hint = "Enter unlock_key"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#64748B"))
            setPadding(24, 20, 24, 20)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F8FAFC"))
                cornerRadius = 16f
            }
        }

        val errorView = TextView(activity).apply {
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#FCA5A5"))
            setPadding(0, 14, 0, 0)
        }

        val submitBtn = Button(activity).apply {
            text = "Submit"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#16A34A"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 16 }
        }

        container.addView(headerView)
        container.addView(keyInput)
        container.addView(submitBtn)
        container.addView(errorView)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("App Locked")
            .setView(container)
            .setCancelable(false)
            .create()

        submitBtn.setOnClickListener {
            val unlockKey = keyInput.text.toString().trim()
            val expectedLong = computeExpectedKey(currentValue)
            val expectedBig = computeExpectedKeyBig(currentValue).toPlainString()

            val isMatch = unlockKey.isNotEmpty() &&
                (unlockKey == expectedLong.toString() || unlockKey == expectedBig)

            if (isMatch) {
                markUnlocked(activity)
                Toast.makeText(activity, "App Unlocked", Toast.LENGTH_LONG).show()
                dialog.dismiss()
                onUnlocked()
            } else {
                errorView.text =
                    "Wrong Unlock Key..ধরুন আপনার মোবাইল 017xxxxxxxx তাহলে unlock key পেতে আপনি " +
                    "$BKASH_NUMBER নম্বরে 100 টাকা bkash করবেন এবং রেফারেন্স হিসেবে " +
                    "$currentValue@017xxxxxxxx লিখে দেবেন ৷ কয়েক সেকেন্ডের মধ্যে Unlock key sms করা হবে ৷"
            }
        }

        dialog.show()
    }
}
