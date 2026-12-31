package com.nazmultech.callerid

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private lateinit var searchInput: EditText
    private lateinit var resultsContainer: LinearLayout

    private val cardPalette = listOf(
        "#EEF2FF" to "#3730A3",
        "#ECFDF5" to "#065F46",
        "#FEF3C7" to "#92400E",
        "#FCE7F3" to "#9D174D",
        "#E0F2FE" to "#075985",
        "#F3E8FF" to "#6B21A8"
    )

    private val filePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        Thread {
            try {
                val content = contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: ""
                val imported = CallerDb.importFromText(this, content, replaceExisting = true)
                runOnUiThread {
                    updateCount()
                    Toast.makeText(this, "Imported $imported contacts", Toast.LENGTH_LONG).show()
                    if (searchInput.text.isNotBlank()) {
                        performSearch(searchInput.text.toString())
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Import error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private val permsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Toast.makeText(this, "Default caller role prompt finished", Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#0F172A"), Color.parseColor("#1E293B"))
            )
        }

        val headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 24)
            background = makeCardBg("#2563EB", "#1D4ED8", radius = 28f)
        }

        val titleView = TextView(this).apply {
            text = "CallerID Dialer Pro"
            textSize = 22f
            setTextColor(Color.WHITE)
        }

        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#DBEAFE"))
            setPadding(0, 6, 0, 0)
        }

        headerCard.addView(titleView)
        headerCard.addView(statusText)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 16, 0, 0)
        }
        val roleBtn = makeActionBtn("Default App", "#7C3AED").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 }
            setOnClickListener { requestDefaultDialer() }
        }
        val importBtn = makeActionBtn("Import .txt", "#059669").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 8 }
            setOnClickListener { filePicker.launch("text/*") }
        }
        row1.addView(roleBtn)
        row1.addView(importBtn)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 0)
        }
        val addBtn = makeActionBtn("+ Add", "#D97706").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { showAddOrEditDialog(existing = null) }
        }
        val bookmarkBtn = makeActionBtn("Bookmarks", "#EAB308").apply {
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 6
                rightMargin = 6
            }
            setOnClickListener { showBookmarksPopupCard() }
        }
        val historyBtn = makeActionBtn("History", "#DB2777").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 6 }
            setOnClickListener { showHistoryPopupCard() }
        }
        row2.addView(addBtn)
        row2.addView(bookmarkBtn)
        row2.addView(historyBtn)

        searchInput = EditText(this).apply {
            hint = "Write multiple words (name / number)..."
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#64748B"))
            setPadding(24, 22, 24, 22)
            background = makeCardBg("#F8FAFC", "#E2E8F0", radius = 20f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 10 }
        }

        val searchBtn = makeActionBtn("Search", "#0284C7").apply {
            setPadding(28, 22, 28, 22)
            setOnClickListener { performSearch(searchInput.text.toString()) }
        }

        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 14, 0, 16)
            addView(searchInput)
            addView(searchBtn)
        }

        resultsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(resultsContainer)
        }

        root.addView(headerCard)
        root.addView(row1)
        root.addView(row2)
        root.addView(searchRow)
        root.addView(scroll)
        setContentView(root)

        ensurePermissions()

        Thread {
            val seeded = CallerDb.ensureBundledAssetsImported(this)
            runOnUiThread {
                updateCount()
                if (seeded > 0) {
                    Toast.makeText(this, "Loaded $seeded bundled contacts", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        updateCount()
    }

    private fun updateCount() {
        val total = CallerDb.count(this)
        val favs = CallerDb.getBookmarks(this).size
        statusText.text = "Saved contacts: $total  •  Bookmarks: $favs"
    }

    private fun requestDefaultDialer() {
        val telecomManager = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        if (telecomManager.defaultDialerPackage == packageName) {
            Toast.makeText(this, "Already set as Default Caller App", Toast.LENGTH_SHORT).show()
            return
        }
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager.isRoleAvailable(RoleManager.ROLE_DIALER) &&
            !roleManager.isRoleHeld(RoleManager.ROLE_DIALER)
        ) {
            try {
                roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                return
            } catch (_: Exception) {
            }
        }
        val intent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).apply {
            putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)
        }
        try {
            roleLauncher.launch(intent)
        } catch (_: Exception) {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }
    }

    private fun ensurePermissions() {
        val needed = listOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.SEND_SMS
        ).filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

        if (needed.isNotEmpty()) {
            permsLauncher.launch(needed.toTypedArray())
        }
    }

    private fun performSearch(query: String) {
        resultsContainer.removeAllViews()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            Toast.makeText(this, "Type one or more words first", Toast.LENGTH_SHORT).show()
            return
        }

        val matches = CallerDb.searchMultiWord(this, trimmed)
        if (matches.isEmpty()) {
            resultsContainer.addView(TextView(this).apply {
                text = "No matching entries found"
                textSize = 16f
                setTextColor(Color.WHITE)
                setPadding(16, 24, 16, 24)
            })
            return
        }

        matches.forEachIndexed { index, entry ->
            val (bgHex, accentHex) = cardPalette[index % cardPalette.size]

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(24, 20, 24, 20)
                background = makeCardBg(bgHex, accentHex, radius = 24f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 14 }
            }

            val starPrefix = if (entry.isBookmarked) "★ " else ""
            val nameView = TextView(this).apply {
                text = "$starPrefix${entry.name}"
                textSize = 18f
                setTextColor(Color.parseColor("#0F172A"))
            }

            val phoneView = TextView(this).apply {
                text = entry.rawPhone
                textSize = 15f
                setTextColor(Color.parseColor(accentHex))
                setPadding(0, 4, 0, 14)
            }

            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

            val callBtn = makeMiniBtn("Call", "#16A34A").apply {
                setOnClickListener { placeCall(entry.rawPhone) }
            }
            val smsBtn = makeMiniBtn("SMS", "#2563EB").apply {
                setOnClickListener { openSms(entry.rawPhone) }
            }
            val starBtn = makeMiniBtn(if (entry.isBookmarked) "Unstar" else "Bookmark", "#7C3AED").apply {
                setOnClickListener {
                    if (CallerDb.setBookmarked(this@MainActivity, entry.phoneKey, !entry.isBookmarked)) {
                        updateCount()
                        performSearch(searchInput.text.toString())
                    }
                }
            }
            val editBtn = makeMiniBtn("Edit", "#D97706").apply {
                setOnClickListener { showAddOrEditDialog(entry) }
            }
            val delBtn = makeMiniBtn("Delete", "#DC2626").apply {
                setOnClickListener {
                    if (CallerDb.delete(this@MainActivity, entry.phoneKey)) {
                        updateCount()
                        performSearch(searchInput.text.toString())
                    }
                }
            }

            btnRow.addView(callBtn)
            btnRow.addView(smsBtn)
            btnRow.addView(starBtn)
            btnRow.addView(editBtn)
            btnRow.addView(delBtn)

            card.addView(nameView)
            card.addView(phoneView)
            card.addView(btnRow)
            resultsContainer.addView(card)
        }
    }

    private fun showBookmarksPopupCard() {
        val bookmarks = CallerDb.getBookmarks(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            background = makeCardBg("#FFFFFF", "#EAB308", radius = 28f)
        }
        card.addView(TextView(this).apply {
            text = "Bookmarked Numbers (${bookmarks.size})"
            textSize = 20f
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(0, 0, 0, 14)
        })

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 900)
            addView(listBox)
        }

        val dialog = AlertDialog.Builder(this)
            .setView(card)
            .setPositiveButton("Close", null)
            .create()

        if (bookmarks.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "No bookmarked numbers yet. Tap Bookmark on any search card."
                setTextColor(Color.DKGRAY)
            })
        } else {
            bookmarks.forEachIndexed { idx, entry ->
                val (bgHex, accentHex) = cardPalette[idx % cardPalette.size]
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(20, 16, 20, 16)
                    background = makeCardBg(bgHex, accentHex, radius = 20f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 12 }
                }
                row.addView(TextView(this).apply {
                    text = "★ ${entry.name}\n${entry.rawPhone}"
                    textSize = 15f
                    setTextColor(Color.parseColor("#0F172A"))
                })
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 10, 0, 0)
                }
                actions.addView(makeMiniBtn("Call", "#16A34A").apply {
                    setOnClickListener { dialog.dismiss(); placeCall(entry.rawPhone) }
                })
                actions.addView(makeMiniBtn("SMS", "#2563EB").apply {
                    setOnClickListener { dialog.dismiss(); openSms(entry.rawPhone) }
                })
                actions.addView(makeMiniBtn("Remove", "#DC2626").apply {
                    setOnClickListener {
                        CallerDb.setBookmarked(this@MainActivity, entry.phoneKey, false)
                        updateCount()
                        dialog.dismiss()
                        showBookmarksPopupCard()
                    }
                })
                row.addView(actions)
                listBox.addView(row)
            }
        }

        card.addView(scroll)
        dialog.show()
    }

    private fun showAddOrEditDialog(existing: CallerEntry?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 12)
        }
        val nameField = EditText(this).apply {
            hint = "Name"
            setText(existing?.name.orEmpty())
        }
        val phoneField = EditText(this).apply {
            hint = "Mobile number"
            setText(existing?.rawPhone.orEmpty())
        }
        box.addView(nameField)
        box.addView(phoneField)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Add New Contact" else "Edit Contact")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val name = nameField.text.toString().trim()
                val phone = phoneField.text.toString().trim()
                val ok = if (existing == null) {
                    CallerDb.upsert(this, phone, name)
                } else {
                    CallerDb.update(this, existing.phoneKey, phone, name)
                }
                if (ok) {
                    updateCount()
                    Toast.makeText(this, "Saved successfully", Toast.LENGTH_SHORT).show()
                    if (searchInput.text.isNotBlank()) performSearch(searchInput.text.toString())
                } else {
                    Toast.makeText(this, "Valid name & mobile required", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showHistoryPopupCard() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            ensurePermissions()
            Toast.makeText(this, "Grant Call Log permission first", Toast.LENGTH_SHORT).show()
            return
        }

        val items = CallHistoryHelper.loadRecent(this)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            background = makeCardBg("#FFFFFF", "#2563EB", radius = 28f)
        }
        card.addView(TextView(this).apply {
            text = "Call History Popup"
            textSize = 20f
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(0, 0, 0, 14)
        })

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 950)
            addView(listBox)
        }

        val dialog = AlertDialog.Builder(this)
            .setView(card)
            .setPositiveButton("Close", null)
            .create()

        if (items.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "No call history found."
                setTextColor(Color.DKGRAY)
            })
        } else {
            items.forEachIndexed { idx, item ->
                val (bgHex, accentHex) = cardPalette[idx % cardPalette.size]
                val rowCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(20, 16, 20, 16)
                    background = makeCardBg(bgHex, accentHex, radius = 20f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 12 }
                }
                rowCard.addView(TextView(this).apply {
                    text = "${item.resolvedName} (${item.number})\n${item.typeLabel} • ${item.timeLabel}"
                    textSize = 14f
                    setTextColor(Color.parseColor("#0F172A"))
                })
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 10, 0, 0)
                }
                actions.addView(makeMiniBtn("Call", "#16A34A").apply {
                    setOnClickListener { dialog.dismiss(); placeCall(item.number) }
                })
                actions.addView(makeMiniBtn("SMS", "#2563EB").apply {
                    setOnClickListener { dialog.dismiss(); openSms(item.number) }
                })
                rowCard.addView(actions)
                listBox.addView(rowCard)
            }
        }

        card.addView(scroll)
        dialog.show()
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

    private fun openSms(number: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}"))
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "No SMS app found", Toast.LENGTH_SHORT).show()
        }
    }

    private fun makeCardBg(fillHex: String, strokeHex: String, radius: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            setStroke(3, Color.parseColor(strokeHex))
            cornerRadius = radius
        }
    }

    private fun makeActionBtn(label: String, colorHex: String): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            background = makeCardBg(colorHex, colorHex, radius = 18f)
        }
    }

    private fun makeMiniBtn(label: String, colorHex: String): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            background = makeCardBg(colorHex, colorHex, radius = 14f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = 8 }
        }
    }
}
