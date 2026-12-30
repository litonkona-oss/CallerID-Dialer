package com.nazmultech.callerid

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var listContainer: LinearLayout
    private lateinit var dialInput: EditText

    private val filePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        try {
            val content = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val imported = CallerDb.importFromLines(this, content)
            statusText.text = "Saved contacts: $imported"
            renderHistory()
            Toast.makeText(this, "Imported $imported numbers", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Import error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val permsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        renderHistory()
    }

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Toast.makeText(this, "Default caller role prompt finished", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        statusText = TextView(this).apply {
            text = "Saved contacts: ${CallerDb.count(this@MainActivity)}"
            textSize = 16f
        }

        val roleBtn = Button(this).apply {
            text = "1. Set as Default Caller App"
            setOnClickListener {
                val roleManager = getSystemService(RoleManager::class.java)
                if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                    !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
                ) {
                    roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                } else {
                    Toast.makeText(this@MainActivity, "Already set as Default Dialer", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val importBtn = Button(this).apply {
            text = "2. Import ~ Delimited .txt"
            setOnClickListener { filePicker.launch("text/plain") }
        }

        dialInput = EditText(this).apply {
            hint = "Search name or enter number to call"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val q = s?.toString().orEmpty()
                    if (q.isBlank()) renderHistory() else renderSearch(q)
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        val callBtn = Button(this).apply {
            text = "Call Number"
            setOnClickListener {
                val num = dialInput.text.toString().trim()
                if (num.isNotEmpty()) placeCall(num)
            }
        }

        val historyTitle = TextView(this).apply {
            text = "Recent Call History (tap to call, long-press to delete)"
            textSize = 14f
            setPadding(0, 16, 0, 8)
        }

        listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(listContainer) }

        root.addView(statusText)
        root.addView(roleBtn)
        root.addView(importBtn)
        root.addView(dialInput)
        root.addView(callBtn)
        root.addView(historyTitle)
        root.addView(scroll)
        setContentView(root)

        ensurePermissions()
    }

    override fun onResume() {
        super.onResume()
        renderHistory()
    }

    private fun ensurePermissions() {
        val needed = listOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE
        ).filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

        if (needed.isNotEmpty()) {
            permsLauncher.launch(needed.toTypedArray())
        } else {
            renderHistory()
        }
    }

    private fun placeCall(number: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            ensurePermissions()
            return
        }
        val uri = Uri.fromParts("tel", number, null)
        val tm = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        try {
            tm.placeCall(uri, Bundle())
        } catch (_: Exception) {
            startActivity(Intent(Intent.ACTION_CALL, uri))
        }
    }

    private fun renderSearch(query: String) {
        listContainer.removeAllViews()
        val matches = CallerDb.search(this, query)
        if (matches.isEmpty()) {
            listContainer.addView(TextView(this).apply { text = "No matching entries in .txt" })
            return
        }
        for ((key, name) in matches) {
            val row = Button(this).apply {
                text = "$name — $key"
                setOnClickListener { placeCall(key) }
            }
            listContainer.addView(row)
        }
    }

    private fun renderHistory() {
        listContainer.removeAllViews()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            listContainer.addView(TextView(this).apply { text = "Grant Call Log permission to view history." })
            return
        }
        val items = CallHistoryHelper.loadRecent(this)
        if (items.isEmpty()) {
            listContainer.addView(TextView(this).apply { text = "No call history found." })
            return
        }
        for (item in items) {
            val row = Button(this).apply {
                text = "${item.resolvedName} (${item.number}) • ${item.typeLabel} • ${item.timeLabel}"
                setOnClickListener { placeCall(item.number) }
                setOnLongClickListener {
                    if (CallHistoryHelper.deleteEntry(this@MainActivity, item.id)) {
                        Toast.makeText(this@MainActivity, "Deleted from history", Toast.LENGTH_SHORT).show()
                        renderHistory()
                    }
                    true
                }
            }
            listContainer.addView(row)
        }
    }
}
