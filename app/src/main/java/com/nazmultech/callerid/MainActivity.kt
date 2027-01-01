package com.nazmultech.callerid

import android.Manifest
import android.app.DatePickerDialog
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

class MainActivity : AppCompatActivity() {

    private val pageSize = 20
    private val maxBackupEntries = 200
    private var currentQuery = ""
    private var currentPage = 0
    private var totalMatches = 0

    private var pendingBackupContent: String? = null
    private var pendingBackupCount: Int = 0

    private lateinit var statusText: TextView
    private lateinit var progressBox: LinearLayout
    private lateinit var loadProgressBar: ProgressBar
    private lateinit var loadProgressLabel: TextView
    private lateinit var searchInput: EditText
    private lateinit var resultsContainer: LinearLayout
    private lateinit var prevBtn: Button
    private lateinit var nextBtn: Button
    private lateinit var pageLabel: TextView

    private lateinit var dialpadDrawer: LinearLayout
    private lateinit var dialDisplay: EditText
    private var isDialpadOpen = false

    private val cardPalette = listOf(
        "#EEF2FF" to "#3730A3",
        "#ECFDF5" to "#065F46",
        "#FEF3C7" to "#92400E",
        "#FCE7F3" to "#9D174D",
        "#E0F2FE" to "#075985",
        "#F3E8FF" to "#6B21A8"
    )

    private val permsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        Toast.makeText(this, "Default caller role prompt finished", Toast.LENGTH_SHORT).show()
    }

    private val createBackupFileLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        val content = pendingBackupContent
        val count = pendingBackupCount
        pendingBackupContent = null
        pendingBackupCount = 0

        if (uri == null || content == null) {
            Toast.makeText(this, "Backup cancelled", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }

        try {
            contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: throw IllegalStateException("Could not open selected location")

            Toast.makeText(
                this,
                "Saved $count contacts to selected location",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Backup failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 18)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#090D16"), Color.parseColor("#1E293B"))
            )
        }

        val headerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 22, 28, 22)
            background = makeCardBg("#1D4ED8", "#60A5FA", radius = 26f)
            elevation = 10f
        }
        headerCard.addView(TextView(this).apply {
            text = "Nazmul's Smart Caller Tool"
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        statusText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#DBEAFE"))
            setPadding(0, 4, 0, 0)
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
            ).apply { topMargin = 10 }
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
            setPadding(0, 12, 0, 0)
        }
        val roleBtn = makeActionBtn("Default App", "#7C3AED").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 6 }
            setOnClickListener { requestDefaultDialer() }
        }
        val importBtn = makeActionBtn("Import", "#059669").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 6; rightMargin = 6
            }
            setOnClickListener { importFromPhoneContacts() }
        }
        val exportBtn = makeActionBtn("Backup", "#4F46E5").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 6 }
            setOnClickListener { showExportDialog() }
        }
        row1.addView(roleBtn)
        row1.addView(importBtn)
        row1.addView(exportBtn)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 0)
        }
        val addBtn = makeActionBtn("+ Add", "#D97706").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 4 }
            setOnClickListener { showAddOrEditDialog(existing = null) }
        }
        val bookmarkBtn = makeActionBtn("Bookmarks", "#EAB308").apply {
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 4; rightMargin = 4
            }
            setOnClickListener { showBookmarksPopupCard() }
        }
        val historyBtn = makeActionBtn("History", "#DB2777").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = 4; rightMargin = 4
            }
            setOnClickListener { showHistoryPopupCard() }
        }
        val explorerBtn = makeActionBtn("Explorer", "#0D9488").apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = 4 }
            setOnClickListener { showHistoryExplorerDialog() }
        }
        row2.addView(addBtn)
        row2.addView(bookmarkBtn)
        row2.addView(historyBtn)
        row2.addView(explorerBtn)

        searchInput = EditText(this).apply {
            hint = "Multiple words (name / number)..."
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#64748B"))
            setPadding(22, 18, 22, 18)
            background = makeCardBg("#F8FAFC", "#CBD5E1", radius = 18f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = 8 }
        }
        val searchBtn = makeActionBtn("Search", "#0284C7").apply {
            setPadding(24, 18, 24, 18)
            setOnClickListener { performSearch(searchInput.text.toString(), page = 0) }
        }
        val searchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 12, 0, 8)
            addView(searchInput)
            addView(searchBtn)
        }

        val pagerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 8)
        }
        prevBtn = makeActionBtn("Prev", "#334155").apply {
            textSize = 12f
            isEnabled = false
            setOnClickListener { performSearch(currentQuery, currentPage - 1) }
        }
        pageLabel = TextView(this).apply {
            text = "Page 0 / 0"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        nextBtn = makeActionBtn("Next", "#334155").apply {
            textSize = 12f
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

        dialpadDrawer = buildFloatingDialpad()

        val toggleDialpadBtn = makeActionBtn("⌨ Quick T9 Dialpad", "#0F766E").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 8 }
            setOnClickListener {
                isDialpadOpen = !isDialpadOpen
                dialpadDrawer.visibility = if (isDialpadOpen) View.VISIBLE else View.GONE
                text = if (isDialpadOpen) "▼ Hide T9 Dialpad" else "⌨ Quick T9 Dialpad"
            }
        }

        root.addView(headerCard)
        root.addView(progressBox)
        root.addView(row1)
        root.addView(row2)
        root.addView(searchRow)
        root.addView(pagerRow)
        root.addView(scroll)
        root.addView(dialpadDrawer)
        root.addView(toggleDialpadBtn)
        setContentView(root)

        UnlockManager.verifyAndShowLockIfNeeded(this) {
            initializeAfterUnlock()
        }
    }

    private fun importFromPhoneContacts() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ensurePermissions()
            Toast.makeText(this, "Grant Contacts permission first, then tap Import again.", Toast.LENGTH_LONG).show()
            return
        }

        showProgress("Reading phone contacts...", 0)
        Thread {
            try {
                val sb = StringBuilder()
                val projection = arrayOf(
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                )

                var readCount = 0
                contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection,
                    null,
                    null,
                    "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                )?.use { cursor ->
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)

                    while (cursor.moveToNext()) {
                        val rawNum = if (numIdx >= 0) cursor.getString(numIdx).orEmpty() else ""
                        val rawName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""

                        val cleanPhone = rawNum.replace(Regex("[^0-9+]"), "").trim()
                        val cleanName = rawName
                            .replace("~", " ")
                            .replace("\n", " ")
                            .replace("\r", " ")
                            .trim()

                        if (CallerDb.normalize(cleanPhone).length >= 6 && cleanName.isNotEmpty()) {
                            sb.append(cleanPhone)
                                .append("~")
                                .append(cleanName)
                                .append("~")
                                .append(AvatarLoader.DEFAULT_AVATAR_URL)
                                .append("\n")
                            readCount++
                        }
                    }
                }

                if (readCount == 0) {
                    runOnUiThread {
                        hideProgress()
                        Toast.makeText(this, "No valid phone contacts found.", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }

                val result = CallerDb.mergeImportABC(this, sb.toString()) { done, total ->
                    val pct = ((done * 100f) / total.coerceAtLeast(1)).toInt()
                    runOnUiThread { showProgress("Importing phone contacts: $done / $total", pct) }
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

    private fun formatKeypadLabel(digit: String, sub: String): SpannableString {
        val full = if (sub.isEmpty()) digit else "$digit\n$sub"
        return SpannableString(full).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, digit.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(1.55f), 0, digit.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (sub.isNotEmpty()) {
                val start = digit.length + 1
                setSpan(RelativeSizeSpan(0.85f), start, full.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun buildFloatingDialpad(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(16, 14, 16, 14)
            background = makeCardBg("#111827", "#38BDF8", radius = 22f)
            elevation = 16f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 8 }
        }

        dialDisplay = EditText(this).apply {
            hint = "Dial number or T9..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            textSize = 20f
            gravity = Gravity.CENTER
            background = makeCardBg("#1E293B", "#475569", radius = 14f)
            setPadding(16, 12, 16, 12)
        }
        box.addView(dialDisplay)

        val keys = listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to "")
        )

        for (rowKeys in keys) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = 6 }
            }
            for ((digit, sub) in rowKeys) {
                val btn = Button(this).apply {
                    text = formatKeypadLabel(digit, sub)
                    textSize = 14f
                    isAllCaps = false
                    setTextColor(Color.WHITE)
                    setPadding(4, 12, 4, 12)
                    background = makeCardBg("#1F2937", "#334155", radius = 12f)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        rightMargin = 6
                    }
                    setOnClickListener {
                        dialDisplay.append(digit)
                        searchInput.setText(dialDisplay.text.toString())
                        performSearch(dialDisplay.text.toString(), 0)
                    }
                }
                row.addView(btn)
            }
            box.addView(row)
        }

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 8 }
        }
        actionRow.addView(makeEqualBtn("⌫ Back", "#475569").apply {
            textSize = 13f
            setOnClickListener {
                val s = dialDisplay.text.toString()
                if (s.isNotEmpty()) {
                    val next = s.dropLast(1)
                    dialDisplay.setText(next)
                    searchInput.setText(next)
                }
            }
        })
        actionRow.addView(makeEqualBtn("Call", "#16A34A").apply {
            textSize = 13f
            setOnClickListener {
                val num = dialDisplay.text.toString().trim()
                if (num.isNotEmpty()) placeCall(num)
            }
        })
        actionRow.addView(makeEqualBtn("Clear", "#DC2626", isLast = true).apply {
            textSize = 13f
            setOnClickListener {
                dialDisplay.setText("")
                searchInput.setText("")
            }
        })
        box.addView(actionRow)
        return box
    }

    private fun getBackupEntries(limit: Int = maxBackupEntries): List<CallerEntry> {
        val query = searchInput.text.toString().trim()
        return if (query.isNotEmpty()) {
            CallerDb.searchMultiWordPaged(this, query, page = 0, pageSize = limit).first.take(limit)
        } else {
            CallerDb.searchMultiWordPaged(this, " ", page = 0, pageSize = limit).first
                .ifEmpty { CallerDb.getBookmarks(this).take(limit) }
                .let {
                    // Fallback to direct paged fetch when space query returns 0
                    val (allFirstPage, _) = CallerDb.searchMultiWordPaged(this, "0", 0, 0)
                    allFirstPage
                }
        }.let {
            if (query.isNotEmpty()) {
                CallerDb.searchMultiWordPaged(this, query, page = 0, pageSize = limit).first.take(limit)
            } else {
                // Fetch up to `limit` contacts directly from SQLite via searchMultiWordPaged with common tokens or all
                val dbHelper = CallerSqliteHelper(applicationContext)
                val list = mutableListOf<CallerEntry>()
                dbHelper.readableDatabase.rawQuery(
                    "SELECT phone_key, raw_phone, name, photo_url, is_bookmarked FROM callers ORDER BY is_bookmarked DESC, name ASC LIMIT ?",
                    arrayOf(limit.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        list.add(
                            CallerEntry(
                                phoneKey = c.getString(0),
                                rawPhone = c.getString(1),
                                name = c.getString(2),
                                photoUrl = c.getString(3) ?: "",
                                isBookmarked = c.getInt(4) == 1
                            )
                        )
                    }
                }
                list
            }
        }
    }

    private fun buildABCContent(entries: List<CallerEntry>): String {
        val sb = StringBuilder()
        for (e in entries) {
            val phone = e.rawPhone.replace("~", " ").trim()
            val name = e.name.replace("~", " ").trim()
            val photo = AvatarLoader.resolveUrl(e.photoUrl)
            sb.append(phone).append('~').append(name).append('~').append(photo).append('\n')
        }
        return sb.toString()
    }

    private fun buildCsvContent(entries: List<CallerEntry>): String {
        fun esc(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""
        val sb = StringBuilder()
        sb.append("phone_key,raw_phone,name,photo_url,is_bookmarked\n")
        for (e in entries) {
            sb.append(esc(e.phoneKey)).append(',')
                .append(esc(e.rawPhone)).append(',')
                .append(esc(e.name)).append(',')
                .append(esc(AvatarLoader.resolveUrl(e.photoUrl))).append(',')
                .append(if (e.isBookmarked) 1 else 0).append('\n')
        }
        return sb.toString()
    }

    private fun showExportDialog() {
        val entries = getBackupEntries(maxBackupEntries)
        if (entries.isEmpty()) {
            Toast.makeText(this, "No contacts available to backup", Toast.LENGTH_SHORT).show()
            return
        }

        val scopeLabel = if (searchInput.text.toString().trim().isNotEmpty()) {
            "search result"
        } else {
            "saved contacts"
        }

        AlertDialog.Builder(this)
            .setTitle("Backup / Export (Max $maxBackupEntries)")
            .setMessage("Exporting ${entries.size} entries from $scopeLabel. Choose format and pick save folder:")
            .setPositiveButton("Export a~b~c (.txt)") { _, _ ->
                launchSaveLocationPicker("txt", buildABCContent(entries), entries.size)
            }
            .setNegativeButton("Export CSV (.csv)") { _, _ ->
                launchSaveLocationPicker("csv", buildCsvContent(entries), entries.size)
            }
            .setNeutralButton("Cancel", null)
            .show()
    }

    private fun launchSaveLocationPicker(ext: String, content: String, count: Int) {
        pendingBackupContent = content
        pendingBackupCount = count
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        createBackupFileLauncher.launch("contacts_${count}_$stamp.$ext")
    }

    private fun initializeAfterUnlock() {
        updateCount()
        ensurePermissions()

        if (CallerDb.count(this) == 0) {
            showProgress("Downloading caller directory...", 0)
            Thread {
                val result = CallerDb.ensureRemoteDataImported(this) { done, total ->
                    val pct = ((done * 100f) / total.coerceAtLeast(1)).toInt()
                    runOnUiThread { showProgress("Initial load: $done / $total", pct) }
                }
                runOnUiThread {
                    hideProgress()
                    updateCount()
                    Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                }
            }.start()
        }
    }

    private fun showContactHistoryPopup(entry: CallerEntry) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            ensurePermissions()
            Toast.makeText(this, "Grant Call Log permission first", Toast.LENGTH_SHORT).show()
            return
        }

        val items = CallHistoryHelper.loadForNumber(this, entry.rawPhone)
        showExplorerResultsPopup(
            title = "${entry.name} History (${items.size})",
            subtitle = entry.rawPhone,
            items = items,
            isLargeWindow = true
        )
    }

    private fun showHistoryExplorerDialog() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            ensurePermissions()
            Toast.makeText(this, "Grant Call Log permission first", Toast.LENGTH_SHORT).show()
            return
        }

        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val startCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -7) }
        val endCal = Calendar.getInstance()

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 24, 36, 12)
        }

        val fromBtn = Button(this).apply {
            text = "From: ${dateFmt.format(startCal.time)}"
            isAllCaps = false
            setOnClickListener {
                DatePickerDialog(
                    this@MainActivity,
                    { _, year, month, day ->
                        startCal.set(year, month, day, 0, 0, 0)
                        text = "From: ${dateFmt.format(startCal.time)}"
                    },
                    startCal.get(Calendar.YEAR),
                    startCal.get(Calendar.MONTH),
                    startCal.get(Calendar.DAY_OF_MONTH)
                ).show()
            }
        }

        val toBtn = Button(this).apply {
            text = "To: ${dateFmt.format(endCal.time)}"
            isAllCaps = false
            setOnClickListener {
                DatePickerDialog(
                    this@MainActivity,
                    { _, year, month, day ->
                        endCal.set(year, month, day, 23, 59, 59)
                        text = "To: ${dateFmt.format(endCal.time)}"
                    },
                    endCal.get(Calendar.YEAR),
                    endCal.get(Calendar.MONTH),
                    endCal.get(Calendar.DAY_OF_MONTH)
                ).show()
            }
        }

        val namePartInput = EditText(this).apply {
            hint = "Name part (optional, e.g. Rahman / নাজমুল)"
        }
        val minSecInput = EditText(this).apply {
            hint = "Min calling time in seconds (e.g. 30)"
            setText("0")
            inputType = InputType.TYPE_CLASS_NUMBER
        }

        form.addView(fromBtn)
        form.addView(toBtn)
        form.addView(namePartInput)
        form.addView(minSecInput)

        AlertDialog.Builder(this)
            .setTitle("Call History Explorer")
            .setView(form)
            .setPositiveButton("Show List") { _, _ ->
                val startDay = startCal.apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis

                val endDay = endCal.apply {
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 59)
                    set(Calendar.MILLISECOND, 999)
                }.timeInMillis

                val namePart = namePartInput.text.toString().trim()
                val minSec = minSecInput.text.toString().trim().toLongOrNull() ?: 0L
                val items = CallHistoryHelper.explore(this, startDay, endDay, minSec, namePart)

                val filterSummary = buildString {
                    append("${dateFmt.format(Date(startDay))} to ${dateFmt.format(Date(endDay))}")
                    if (namePart.isNotEmpty()) append(" • Name: \"$namePart\"")
                }

                showExplorerResultsPopup(
                    title = "Explorer (${items.size}) • ≥${minSec}s",
                    subtitle = filterSummary,
                    items = items,
                    isLargeWindow = true
                )
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showExplorerResultsPopup(
        title: String,
        subtitle: String,
        items: List<CallHistoryItem>,
        isLargeWindow: Boolean = false
    ) {
        val summary = CallHistoryHelper.summarize(items)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            background = makeCardBg("#FFFFFF", "#0D9488", radius = 28f)
        }
        card.addView(TextView(this).apply {
            text = title
            textSize = if (isLargeWindow) 23f else 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
        })
        card.addView(TextView(this).apply {
            text = subtitle
            textSize = if (isLargeWindow) 14f else 12f
            setTextColor(Color.parseColor("#475569"))
            setPadding(0, 4, 0, 12)
        })

        val analyticsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
            background = makeCardBg("#0F172A", "#0D9488", radius = 18f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 14 }
        }
        analyticsBox.addView(TextView(this).apply {
            text = "Analytics • Calls: ${summary.totalCalls} • Talk: ${CallHistoryHelper.formatTotalTalkTime(summary.totalDurationSec)}"
            textSize = if (isLargeWindow) 15f else 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#5EEAD4"))
        })
        analyticsBox.addView(TextView(this).apply {
            text = "In: ${summary.incomingCount}  Out: ${summary.outgoingCount}  Missed: ${summary.missedCount}  Rej: ${summary.rejectedCount}"
            textSize = if (isLargeWindow) 14f else 12f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, 4, 0, 0)
        })
        if (summary.topCallers.isNotEmpty()) {
            val topText = summary.topCallers.joinToString(" | ") {
                "${it.name.take(14)} (${it.totalSec}s)"
            }
            analyticsBox.addView(TextView(this).apply {
                text = "Top: $topText"
                textSize = if (isLargeWindow) 13f else 11f
                setTextColor(Color.parseColor("#FDE68A"))
                setPadding(0, 4, 0, 0)
            })
        }
        card.addView(analyticsBox)

        val scrollHeight = if (isLargeWindow) 1180 else 820
        val avatarSize = if (isLargeWindow) 148 else 104

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, scrollHeight)
            addView(listBox)
        }
        val dialog = AlertDialog.Builder(this).setView(card).setPositiveButton("Close", null).create()

        if (items.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "No calls matched this filter."
                textSize = if (isLargeWindow) 16f else 14f
                setTextColor(Color.DKGRAY)
            })
        } else {
            items.forEachIndexed { idx, item ->
                val (bgHex, accentHex) = cardPalette[idx % cardPalette.size]
                val entry = CallerDb.lookup(this, item.number)
                val resolvedPhoto = AvatarLoader.resolveUrl(entry?.photoUrl)
                val rowCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(20, 16, 20, 16)
                    background = makeCardBg(bgHex, accentHex, radius = 20f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 14 }
                }
                val (frame, avatar) = AvatarLoader.create3DFrame(this, sizePx = avatarSize, accentHex = accentHex)
                AvatarLoader.loadInto(this, resolvedPhoto, avatar)
                openUrlOnClick(frame, resolvedPhoto)

                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = 16
                    }
                }
                col.addView(TextView(this).apply {
                    text = item.resolvedName
                    textSize = if (isLargeWindow) 18f else 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#0F172A"))
                })
                col.addView(TextView(this).apply {
                    text = "${item.number} • ${item.typeLabel} • ${CallHistoryHelper.formatDuration(item.durationSec)}"
                    textSize = if (isLargeWindow) 14f else 12f
                    setTextColor(Color.parseColor(accentHex))
                })
                col.addView(TextView(this).apply {
                    text = item.timeLabel
                    textSize = if (isLargeWindow) 13f else 11f
                    setTextColor(Color.parseColor("#475569"))
                })
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 10, 0, 0)
                }
                actions.addView(makeEqualBtn("Call", "#16A34A").apply {
                    textSize = if (isLargeWindow) 13f else 11f
                    setOnClickListener { dialog.dismiss(); placeCall(item.number) }
                })
                actions.addView(makeEqualBtn("SMS", "#2563EB", isLast = true).apply {
                    textSize = if (isLargeWindow) 13f else 11f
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
        if (UnlockManager.isUnlocked(this)) {
            updateCount()
        }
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
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.WRITE_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.SEND_SMS,
            Manifest.permission.RECORD_AUDIO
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
            val resolvedPhoto = AvatarLoader.resolveUrl(entry.photoUrl)

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(20, 18, 20, 18)
                background = makeCardBg(bgHex, accentHex, radius = 24f)
                elevation = 8f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 14 }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val (frame, avatarView) = AvatarLoader.create3DFrame(this, sizePx = 140, accentHex = accentHex)
            AvatarLoader.loadInto(this, resolvedPhoto, avatarView)
            openUrlOnClick(frame, resolvedPhoto)

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    leftMargin = 16
                }
            }

            val nameParts = entry.name.split(",", limit = 2)
            val primaryName = nameParts[0].trim()
            val subtitleInfo = if (nameParts.size > 1) nameParts[1].trim() else ""
            val starPrefix = if (entry.isBookmarked) "★ " else ""

            infoCol.addView(TextView(this).apply {
                text = "$starPrefix$primaryName"
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor("#0F172A"))
            })
            if (subtitleInfo.isNotEmpty()) {
                infoCol.addView(TextView(this).apply {
                    text = subtitleInfo
                    textSize = 13f
                    setTextColor(Color.parseColor("#475569"))
                    setPadding(0, 2, 0, 2)
                })
            }
            infoCol.addView(TextView(this).apply {
                text = entry.rawPhone
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(accentHex))
                setPadding(0, 2, 0, 0)
            })

            val historyIconBtn = Button(this).apply {
                text = "🕒"
                textSize = 14f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = makeCardBg("#0EA5E9", "#0284C7", radius = 24f)
                minimumWidth = 0
                minWidth = 0
                setPadding(18, 8, 18, 8)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = 8 }
                setOnClickListener { showContactHistoryPopup(entry) }
            }

            topRow.addView(frame)
            topRow.addView(infoCol)
            topRow.addView(historyIconBtn)

            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 14, 0, 0)
            }

            val starLabel = if (entry.isBookmarked) "Unstar" else "Star"
            val starColor = if (entry.isBookmarked) "#CA8A04" else "#7C3AED"

            btnRow.addView(makeEqualBtn("Call", "#16A34A").apply {
                setOnClickListener { placeCall(entry.rawPhone) }
            })
            btnRow.addView(makeEqualBtn("SMS", "#2563EB").apply {
                setOnClickListener { openSms(entry.rawPhone) }
            })
            btnRow.addView(makeEqualBtn(starLabel, starColor).apply {
                setOnClickListener {
                    if (CallerDb.setBookmarked(this@MainActivity, entry.phoneKey, !entry.isBookmarked)) {
                        updateCount()
                        performSearch(currentQuery, currentPage)
                    }
                }
            })
            btnRow.addView(makeEqualBtn("Edit", "#D97706").apply {
                setOnClickListener { showAddOrEditDialog(entry) }
            })
            btnRow.addView(makeEqualBtn("Del", "#DC2626", isLast = true).apply {
                setOnClickListener {
                    if (CallerDb.delete(this@MainActivity, entry.phoneKey)) {
                        updateCount()
                        performSearch(currentQuery, currentPage)
                    }
                }
            })

            card.addView(topRow)
            card.addView(btnRow)
            resultsContainer.addView(card)
        }
    }

    private fun openUrlOnClick(frame: View, url: String) {
        frame.isClickable = true
        frame.isFocusable = true
        frame.setOnClickListener {
            val target = AvatarLoader.resolveUrl(url)
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
            } catch (_: Exception) {
                Toast.makeText(this, "Could not open browser", Toast.LENGTH_SHORT).show()
            }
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
            setPadding(26, 26, 26, 26)
            background = makeCardBg("#FFFFFF", "#EAB308", radius = 28f)
        }
        card.addView(TextView(this).apply {
            text = "Bookmarked Numbers (${bookmarks.size})"
            textSize = 23f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            setPadding(0, 0, 0, 16)
        })

        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1180)
            addView(listBox)
        }
        val dialog = AlertDialog.Builder(this).setView(card).setPositiveButton("Close", null).create()

        if (bookmarks.isEmpty()) {
            listBox.addView(TextView(this).apply {
                text = "No bookmarked numbers yet."
                textSize = 16f
                setTextColor(Color.DKGRAY)
            })
        } else {
            bookmarks.forEachIndexed { idx, entry ->
                val (bgHex, accentHex) = cardPalette[idx % cardPalette.size]
                val resolvedPhoto = AvatarLoader.resolveUrl(entry.photoUrl)
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(20, 16, 20, 16)
                    background = makeCardBg(bgHex, accentHex, radius = 20f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 14 }
                }
                val (frame, avatar) = AvatarLoader.create3DFrame(this, sizePx = 156, accentHex = accentHex)
                AvatarLoader.loadInto(this, resolvedPhoto, avatar)
                openUrlOnClick(frame, resolvedPhoto)

                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = 16
                    }
                }
                col.addView(TextView(this).apply {
                    text = "★ ${entry.name}"
                    textSize = 18f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.parseColor("#0F172A"))
                })
                col.addView(TextView(this).apply {
                    text = entry.rawPhone
                    textSize = 15f
                    setTextColor(Color.parseColor(accentHex))
                })
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 10, 0, 0)
                }
                actions.addView(makeEqualBtn("Call", "#16A34A").apply {
                    textSize = 13f
                    setOnClickListener { dialog.dismiss(); placeCall(entry.rawPhone) }
                })
                actions.addView(makeEqualBtn("SMS", "#2563EB").apply {
                    textSize = 13f
                    setOnClickListener { dialog.dismiss(); openSms(entry.rawPhone) }
                })
                actions.addView(makeEqualBtn("Unstar", "#CA8A04", isLast = true).apply {
                    textSize = 13f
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
            hint = "Photo URL (default: user.jpg)"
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
        showExplorerResultsPopup(
            title = "Call History Popup",
            subtitle = "Recent ${items.size} calls",
            items = items,
            isLargeWindow = true
        )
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
            textSize = 12f
            isAllCaps = false
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = makeCardBg(colorHex, colorHex, radius = 18f)
        }
    }

    private fun makeEqualBtn(label: String, colorHex: String, isLast: Boolean = false): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = makeCardBg(colorHex, colorHex, radius = 12f)
            setPadding(4, 10, 4, 10)
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                if (!isLast) rightMargin = 6
            }
        }
    }
}
