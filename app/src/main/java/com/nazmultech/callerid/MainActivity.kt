package com.nazmultech.callerid

import android.Manifest
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlin.math.ceil

class MainActivity : AppCompatActivity() {

    private val pageSize = 20
    private var currentQuery = ""
    private var currentPage = 0
    private var totalMatches = 0

    private lateinit var statusText: TextView
    private lateinit var progressBox: LinearLayout
    private lateinit var loadProgressBar: ProgressBar
    private lateinit var loadProgressLabel: TextView
    private lateinit var searchInput: EditText
    private lateinit var resultsContainer: LinearLayout
    private lateinit var prevBtn: Button
    private lateinit var nextBtn: Button
    private lateinit var pageLabel: TextView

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
        showProgress("Validating & merging a~b~c file...", 0)
        Thread {
            try {
                val content = contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    ?: ""
                val result = CallerDb.mergeImportABC(this, content) { done, total ->
                    val pct = ((done * 100f) / total.coerceAtLeast(1)).toInt()
                    runOnUiThread { showProgress("Merging: $done / $total", pct) }
                }
                runOnUiThread {
                    hideProgress()
                    updateCount()
                    Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                    if (result.ok && currentQuery.isNotBlank()) {
                        performSearch(currentQuery, currentPage)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    hideProgress()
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
        headerCard.addView(TextView(this).apply {
            text = "CallerID Dialer Pro"
            textSize = 22f
            setTextColor(Color.WHITE)
        })
        statusText = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#DBEAFE"))
            setPadding(0, 6, 0, 0)
        }
        headerCard.addView(statusText)

        progressBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(16, 12, 16, 12)
            background = makeCardBg("#1E293B", "#38BDF8", radius = 16f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 12 }
        }
        loadProgressLabel = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
        }
        loadProgressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 6 }
        }
        progressBox.addView(loadProgressLabel)
        progressBox.addView(loadProgressBar)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 14, 0, 0)
        }
        val roleBtn = makeActionBtn("Default App", "#7C3AED").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 }
            setOnClickListener { requestDefaultDialer() }
        }
        val importBtn = makeActionBtn("Merge a~b~c", "#059669").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 8 }
            setOnClickListener { filePicker.launch("text/*") }
        }
        row1.addView(roleBtn)
        row1.addView(importBtn)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10, 0, 0)
        }
        val addBtn = makeActionBtn("+ Add", "#D97706").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { showAddOrEditDialog(existing = null) }
        }
        val bookmarkBtn = makeActionBtn("Bookmarks", "#EAB308").apply {
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 6; rightMargin = 6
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
            hint = "Multiple words (name / number)..."
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#64748B"))
            setPadding(24, 20, 24, 20)
            background = makeCardBg("#F8FAFC", "#E2E8F0", radius = 20f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 10 }
        }
        val searchBtn = makeActionBtn("Search", "#0284C7").apply {
            setPadding(26, 20, 26, 20)
            setOnClickListener { performSearch(searchInput.text.toString(), page = 0) }
        }
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 14, 0, 10)
            addView(searchInput)
            addView(searchBtn)
        }

        val pagerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 10)
        }
        prevBtn = makeMiniBtn("Prev", "#334155").apply {
            isEnabled = false
            setOnClickListener { performSearch(currentQuery, currentPage - 1) }
        }
        pageLabel = TextView(this).apply {
            text = "Page 0 / 0"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        nextBtn = makeMiniBtn("Next", "#334155").apply {
            isEnabled = false
            setOnClickListener { performSearch(currentQuery, currentPage + 1) }
        }
        pagerRow.addView(prevBtn)
        pagerRow.addView(pageLabel)
        pagerRow.addView(nextBtn)

        resultsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(resultsContainer)
        }

        root.addView(headerCard)
        root.addView(progressBox)
        root.addView(row1)
        root.addView(row2)
        root.addView(searchRow)
        root.addView(pagerRow)
        root.addView(scroll)
        setContentView(root)

        updateCount()
        ensurePermissions()

        if (CallerDb.count(this) == 0) {
            showProgress("Initial load from caller_data.txt...", 0)
            Thread {
                val seeded = CallerDb.ensureBundledAssetsImported(this) { done, total ->
                    val pct = ((done * 100f) / total.coerceAtLeast(1)).toInt()
                    runOnUiThread { showProgress("Initial load: $done / $total", pct) }
                }
                runOnUiThread {
                    hideProgress()
                    updateCount()
                    if (seeded > 0) {
                        Toast.makeText(this, "Loaded $seeded bundled contacts", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        }
    }

    private fun showProgress(label: String, pct: Int) {
        progressBox.visibility = View.VISIBLE
        loadProgressLabel.text = "$label ($pct%)"
        loadProgressBar.progress = pct.coerceIn(0, 100)
    }

    private fun hideProgress() {
        progressBox.visibility = View.GONE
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

    private fun performSearch(query: String, page: Int) {
        currentQuery = query.trim()
        resultsContainer.removeAllViews()

        if (currentQuery.isEmpty()) {
            totalMatches = 0
            currentPage = 0
            updatePagerUi()
            Toast.makeText(this, "Type one or more words first", Toast.LENGTH_SHORT).show()
            return
        }

        val (matches, total) = CallerDb.searchMultiWordPaged(this, currentQuery, page, pageSize)
        totalMatches = total
        val totalPages = if (total == 0) 0 else ceil(total.toDouble() / pageSize).toInt()
        currentPage = if (totalPages == 0) 0 else page.coerceIn(0, totalPages - 1)
        updatePagerUi()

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
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(20, 18, 20, 18)
                background = makeCardBg(bgHex, accentHex, radius = 24f)
                elevation = 8f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 14 }
            }

            val (frame, avatarView) = AvatarLoader.create3DFrame(this, sizePx = 156, accentHex = accentHex)
            AvatarLoader.loadInto(this, entry.photoUrl, avatarView)
            attachUrlPopup(frame, entry.name, entry.photoUrl)

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = 16
                }
            }

            val starPrefix = if (entry.isBookmarked) "★ " else ""
            infoCol.addView(TextView(this).apply {
                text = "$starPrefix${entry.name}"
                textSize = 17f
                setTextColor(Color.parseColor("#0F172A"))
            })
            infoCol.addView(TextView(this).apply {
                text = entry.rawPhone
                textSize = 14f
                setTextColor(Color.parseColor(accentHex))
                setPadding(0, 2, 0, 10)
            })

            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(makeMiniBtn("Call", "#16A34A").apply {
                setOnClickListener { placeCall(entry.rawPhone) }
            })
            btnRow.addView(makeMiniBtn("SMS", "#2563EB").apply {
                setOnClickListener { openSms(entry.rawPhone) }
            })
            btnRow.addView(makeMiniBtn(if (entry.isBookmarked) "Unstar" else "Star", "#7C3AED").apply {
                setOnClickListener {
                    if (CallerDb.setBookmarked(this@MainActivity, entry.phoneKey, !entry.isBookmarked)) {
                        updateCount()
                        performSearch(currentQuery, currentPage)
                    }
                }
            })
            btnRow.addView(makeMiniBtn("Edit", "#D97706").apply {
                setOnClickListener { showAddOrEditDialog(entry) }
            })
            btnRow.addView(makeMiniBtn("Del", "#DC2626").apply {
                setOnClickListener {
                    if (CallerDb.delete(this@MainActivity, entry.phoneKey)) {
                        updateCount()
                        performSearch(currentQuery, currentPage)
                    }
                }
            })

            infoCol.addView(btnRow)
            card.addView(frame)
            card.addView(infoCol)
            resultsContainer.addView(card)
        }
    }

    private fun attachUrlPopup(frame: View, title: String, photoUrl: String) {
        frame.isClickable = true
        frame.isFocusable = true
        frame.setOnClickListener {
            val shownUrl = if (photoUrl.isBlank()) "(No URL saved for this contact)" else photoUrl
            AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(shownUrl)
                .setPositiveButton("Copy") { _, _ ->
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Photo URL", shownUrl))
                    Toast.makeText(this, "URL copied", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Open in Chrome") { _, _ ->
                    if (AvatarLoader.isValidHttpUrl(shownUrl)) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(shownUrl)))
                    }
                }
                .setNeutralButton("Close", null)
                .show()
        }
    }

    private fun updatePagerUi() {
        val totalPages = if (totalMatches == 0) 0 else ceil(totalMatches.toDouble() / pageSize).toInt()
        val shownPage = if (totalPages == 0) 0 else currentPage + 1
        pageLabel.text = "Page $shownPage / $totalPages ($totalMatches)"
        prevBtn.isEnabled = currentPage > 0
        nextBtn.isEnabled = totalPages > 0 && currentPage < totalPages - 1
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
        val dialog = AlertDialog.Builder(this).setView(card).setPositiveButton("Close", null).create()

        if (bookmarks.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "No bookmarked numbers yet."
                setTextColor(Color.DKGRAY)
            })
        } else {
            bookmarks.forEachIndexed { idx, entry ->
                val (bgHex, accentHex) = cardPalette[idx % cardPalette.size]
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(18, 14, 18, 14)
                    background = makeCardBg(bgHex, accentHex, radius = 20f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 12 }
                }
                val (frame, avatar) = AvatarLoader.create3DFrame(this, sizePx = 112, accentHex = accentHex)
                AvatarLoader.loadInto(this, entry.photoUrl, avatar)
                attachUrlPopup(frame, entry.name, entry.photoUrl)

                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = 14
                    }
                }
                col.addView(TextView(this).apply {
                    text = "★ ${entry.name}\n${entry.rawPhone}"
                    textSize = 14f
                    setTextColor(Color.parseColor("#0F172A"))
                })
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 8, 0, 0)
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
                col.addView(actions)
                row.addView(frame)
                row.addView(col)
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
        val photoField = EditText(this).apply {
            hint = "Photo URL (https://...)"
            setText(existing?.photoUrl.orEmpty())
        }
        box.addView(nameField)
        box.addView(phoneField)
        box.addView(photoField)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Add New Contact" else "Edit Contact")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val name = nameField.text.toString().trim()
                val phone = phoneField.text.toString().trim()
                val photo = photoField.text.toString().trim()
                val ok = if (existing == null) {
                    CallerDb.upsert(this, phone, name, photo)
                } else {
                    CallerDb.update(this, existing.phoneKey, phone, name, photo)
                }
                if (ok) {
                    updateCount()
                    Toast.makeText(this, "Saved successfully", Toast.LENGTH_SHORT).show()
                    if (currentQuery.isNotBlank()) performSearch(currentQuery, currentPage)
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
        val dialog = AlertDialog.Builder(this).setView(card).setPositiveButton("Close", null).create()

        if (items.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "No call history found."
                setTextColor(Color.DKGRAY)
            })
        } else {
            items.forEachIndexed { idx, item ->
                val (bgHex, accentHex) = cardPalette[idx % cardPalette.size]
                val entry = CallerDb.lookup(this, item.number)
                val rowCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(18, 14, 18, 14)
                    background = makeCardBg(bgHex, accentHex, radius = 20f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 12 }
                }
                val (frame, avatar) = AvatarLoader.create3DFrame(this, sizePx = 104, accentHex = accentHex)
                AvatarLoader.loadInto(this, entry?.photoUrl, avatar)
                attachUrlPopup(frame, item.resolvedName, entry?.photoUrl.orEmpty())

                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = 14
                    }
                }
                col.addView(TextView(this).apply {
                    text = "${item.resolvedName} (${item.number})\n${item.typeLabel} • ${item.timeLabel}"
                    textSize = 13f
                    setTextColor(Color.parseColor("#0F172A"))
                })
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 8, 0, 0)
                }
                actions.addView(makeMiniBtn("Call", "#16A34A").apply {
                    setOnClickListener { dialog.dismiss(); placeCall(item.number) }
                })
                actions.addView(makeMiniBtn("SMS", "#2563EB").apply {
                    setOnClickListener { dialog.dismiss(); openSms(item.number) }
                })
                col.addView(actions)
                rowCard.addView(frame)
                rowCard.addView(col)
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
            textSize = 10f
            setTextColor(Color.WHITE)
            background = makeCardBg(colorHex, colorHex, radius = 12f)
            setPadding(16, 6, 16, 6)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = 6 }
        }
    }
}
