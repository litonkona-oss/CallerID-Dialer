package com.nazmultech.callerid

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.net.HttpURLConnection
import java.net.URL

data class CallerEntry(
    val phoneKey: String,
    val rawPhone: String,
    val name: String,
    val photoUrl: String = "",
    val isBookmarked: Boolean = false
)

data class ImportResult(
    val ok: Boolean,
    val importedCount: Int,
    val skippedDuplicateCount: Int = 0,
    val skippedBlankCount: Int = 0,
    val message: String
)

class CallerSqliteHelper(context: Context) :
    SQLiteOpenHelper(context, "caller_data.db", null, 4) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE callers (
                phone_key TEXT PRIMARY KEY,
                raw_phone TEXT NOT NULL,
                name TEXT NOT NULL,
                photo_url TEXT NOT NULL DEFAULT '',
                is_bookmarked INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_callers_name ON callers(name)")
        db.execSQL("CREATE INDEX idx_callers_bookmark ON callers(is_bookmarked)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            try {
                db.execSQL("ALTER TABLE callers ADD COLUMN is_bookmarked INTEGER NOT NULL DEFAULT 0")
            } catch (_: Exception) {
            }
        }
        if (oldVersion < 4) {
            try {
                db.execSQL("ALTER TABLE callers ADD COLUMN photo_url TEXT NOT NULL DEFAULT ''")
            } catch (_: Exception) {
                db.execSQL("DROP TABLE IF EXISTS callers")
                onCreate(db)
            }
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_callers_name ON callers(name)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_callers_bookmark ON callers(is_bookmarked)")
    }
}

object CallerDb {
    // Option A: caller_data.txt stays inside public_html/caller_store/ (blocked by .htaccess)
    // and is only read server-side by caller_seed.php after token + rate-limit checks.
    const val SEED_ENDPOINT_URL = "https://nazmultech.com/api/caller_seed.php"
    private const val SEED_API_KEY = "8hago8f4c8a2e71b0d6e35c19a4f82e7b0d3c6a1f9e4b2d8c7a5e1f3b6d9c0a2e4f8b"

    private var helper: CallerSqliteHelper? = null

    private fun db(context: Context): SQLiteDatabase {
        if (helper == null) {
            helper = CallerSqliteHelper(context.applicationContext)
        }
        return helper!!.writableDatabase
    }

    fun normalize(raw: String): String {
        val digits = raw.replace(Regex("[^0-9]"), "")
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    private fun parseABC(line: String): Triple<String, String, String>? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split("~")
        if (parts.size != 3) return null
        val phone = parts[0].trim()
        val name = parts[1].trim()
        val photoUrl = parts[2].trim().ifEmpty { AvatarLoader.DEFAULT_AVATAR_URL }
        if (normalize(phone).length < 6 || name.isEmpty()) return null
        if (!AvatarLoader.isValidHttpUrl(photoUrl)) return null
        return Triple(phone, name, photoUrl)
    }

    private fun parseFallbackAB(line: String): Triple<String, String, String>? {
        val trimmed = line.trim()
        if (!trimmed.contains("~")) return null
        val parts = trimmed.split("~", limit = 2)
        if (parts.size != 2) return null
        val phone = parts[0].trim()
        val name = parts[1].trim()
        if (normalize(phone).length < 6 || name.isEmpty()) return null
        return Triple(phone, name, AvatarLoader.DEFAULT_AVATAR_URL)
    }

    fun ensureBundledAssetsImported(
        context: Context,
        onProgress: (processedLines: Int, totalLines: Int) -> Unit = { _, _ -> }
    ): Int {
        if (count(context) > 0) return 0
        return try {
            val lines = context.assets.open("caller_data.txt")
                .bufferedReader(Charsets.UTF_8)
                .readLines()
            val total = lines.size.coerceAtLeast(1)
            val database = db(context)
            var imported = 0

            database.beginTransaction()
            try {
                lines.forEachIndexed { idx, line ->
                    val parsed = parseABC(line) ?: parseFallbackAB(line)
                    if (parsed != null) {
                        val (rawPhone, name, photoUrl) = parsed
                        val key = normalize(rawPhone)
                        if (key.isNotEmpty()) {
                            val values = ContentValues().apply {
                                put("phone_key", key)
                                put("raw_phone", rawPhone)
                                put("name", name)
                                put("photo_url", photoUrl)
                                put("is_bookmarked", 0)
                            }
                            val res = database.insertWithOnConflict(
                                "callers",
                                null,
                                values,
                                SQLiteDatabase.CONFLICT_IGNORE
                            )
                            if (res != -1L) imported++
                        }
                    }
                    if (idx % 250 == 0 || idx == lines.lastIndex) {
                        onProgress(idx + 1, total)
                    }
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            imported
        } catch (_: Exception) {
            0
        }
    }

    fun ensureRemoteDataImported(
        context: Context,
        endpointUrl: String = SEED_ENDPOINT_URL,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): ImportResult {
        if (count(context) > 0) {
            return ImportResult(true, 0, 0, 0, "Database already populated.")
        }

        val appId = UnlockManager.getOrCreateAppId(context)

        return try {
            val conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                setRequestProperty("Accept", "text/plain")
                setRequestProperty("X-Caller-Key", SEED_API_KEY)
                setRequestProperty("X-App-Id", appId.toString())
            }

            conn.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write("app_id=$appId")
                writer.flush()
            }

            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                val code = conn.responseCode
                conn.disconnect()
                return ImportResult(false, 0, 0, 0, "Server rejected request (HTTP $code).")
            }

            val content = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()

            mergeImportABC(context, content, onProgress)
        } catch (e: Exception) {
            ImportResult(false, 0, 0, 0, "Download failed: ${e.message}")
        }
    }

    fun mergeImportABC(
        context: Context,
        content: String,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): ImportResult {
        val cleanedContent = content.removePrefix("\uFEFF")
        val lines = cleanedContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        if (lines.isEmpty()) {
            return ImportResult(false, 0, 0, 0, "Selected file is empty.")
        }

        val validRows = mutableListOf<Triple<String, String, String>>()
        var skippedBlank = 0
        var skippedInvalid = 0

        for (line in lines) {
            val parts = line.split("~")
            if (parts.size != 3) {
                skippedInvalid++
                continue
            }
            val phone = parts[0].trim()
            val name = parts[1].trim()
            val photoUrl = parts[2].trim().ifEmpty { AvatarLoader.DEFAULT_AVATAR_URL }

            if (normalize(phone).length < 6 || !AvatarLoader.isValidHttpUrl(photoUrl)) {
                skippedInvalid++
                continue
            }

            if (name.isEmpty()) {
                skippedBlank++
                continue
            }

            validRows.add(Triple(phone, name, photoUrl))
        }

        if (validRows.isEmpty()) {
            return ImportResult(
                false,
                0,
                0,
                skippedBlank,
                "No valid a~b~c contacts found (skipped $skippedInvalid invalid, $skippedBlank blank)."
            )
        }

        val database = db(context)
        val existingKeys = mutableSetOf<String>()
        database.rawQuery("SELECT phone_key FROM callers", null).use { c ->
            while (c.moveToNext()) existingKeys.add(c.getString(0))
        }

        var imported = 0
        var skippedDuplicates = 0
        val total = validRows.size

        database.beginTransaction()
        try {
            validRows.forEachIndexed { idx, (rawPhone, name, photoUrl) ->
                val key = normalize(rawPhone)
                if (existingKeys.contains(key)) {
                    skippedDuplicates++
                } else {
                    val values = ContentValues().apply {
                        put("phone_key", key)
                        put("raw_phone", rawPhone)
                        put("name", name)
                        put("photo_url", photoUrl)
                        put("is_bookmarked", 0)
                    }
                    val res = database.insertWithOnConflict(
                        "callers",
                        null,
                        values,
                        SQLiteDatabase.CONFLICT_IGNORE
                    )
                    if (res != -1L) {
                        existingKeys.add(key)
                        imported++
                    } else {
                        skippedDuplicates++
                    }
                }

                if (idx % 200 == 0 || idx == validRows.lastIndex) {
                    onProgress(idx + 1, total)
                }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }

        val msg = "Imported $imported new contacts (skipped $skippedDuplicates duplicates, $skippedBlank blank, $skippedInvalid invalid)."
        return ImportResult(true, imported, skippedDuplicates, skippedBlank, msg)
    }

    fun exportAsABC(context: Context): String {
        val sb = StringBuilder()
        db(context).rawQuery(
            "SELECT raw_phone, name, photo_url FROM callers ORDER BY is_bookmarked DESC, name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val phone = c.getString(0).orEmpty().replace("~", " ")
                val name = c.getString(1).orEmpty().replace("~", " ")
                val photo = AvatarLoader.resolveUrl(c.getString(2))
                sb.append(phone).append('~').append(name).append('~').append(photo).append('\n')
            }
        }
        return sb.toString()
    }

    fun exportAsCsv(context: Context): String {
        fun esc(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""
        val sb = StringBuilder()
        sb.append("phone_key,raw_phone,name,photo_url,is_bookmarked\n")
        db(context).rawQuery(
            "SELECT phone_key, raw_phone, name, photo_url, is_bookmarked FROM callers ORDER BY is_bookmarked DESC, name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                sb.append(esc(c.getString(0).orEmpty())).append(',')
                    .append(esc(c.getString(1).orEmpty())).append(',')
                    .append(esc(c.getString(2).orEmpty())).append(',')
                    .append(esc(AvatarLoader.resolveUrl(c.getString(3)))).append(',')
                    .append(c.getInt(4)).append('\n')
            }
        }
        return sb.toString()
    }

    fun upsert(
        context: Context,
        rawPhone: String,
        name: String,
        photoUrl: String = "",
        bookmark: Boolean = false
    ): Boolean {
        val cleanPhone = rawPhone.trim()
        val cleanName = name.trim()
        val cleanUrl = AvatarLoader.resolveUrl(photoUrl)
        val key = normalize(cleanPhone)
        if (key.isEmpty() || cleanName.isEmpty()) return false

        val existingFlag = if (bookmark) 1 else {
            db(context).rawQuery(
                "SELECT is_bookmarked FROM callers WHERE phone_key = ? LIMIT 1",
                arrayOf(key)
            ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        }

        val values = ContentValues().apply {
            put("phone_key", key)
            put("raw_phone", cleanPhone)
            put("name", cleanName)
            put("photo_url", cleanUrl)
            put("is_bookmarked", existingFlag)
        }
        return db(context).insertWithOnConflict(
            "callers",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        ) != -1L
    }

    fun update(
        context: Context,
        oldPhoneKey: String,
        newRawPhone: String,
        newName: String,
        newPhotoUrl: String
    ): Boolean {
        val cleanPhone = newRawPhone.trim()
        val cleanName = newName.trim()
        val cleanUrl = AvatarLoader.resolveUrl(newPhotoUrl)
        val newKey = normalize(cleanPhone)
        if (newKey.isEmpty() || cleanName.isEmpty()) return false

        val database = db(context)
        val oldBookmark = database.rawQuery(
            "SELECT is_bookmarked FROM callers WHERE phone_key = ? LIMIT 1",
            arrayOf(oldPhoneKey)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

        database.beginTransaction()
        try {
            if (oldPhoneKey != newKey) {
                database.delete("callers", "phone_key = ?", arrayOf(oldPhoneKey))
            }
            val values = ContentValues().apply {
                put("phone_key", newKey)
                put("raw_phone", cleanPhone)
                put("name", cleanName)
                put("photo_url", cleanUrl)
                put("is_bookmarked", oldBookmark)
            }
            database.insertWithOnConflict(
                "callers",
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
            database.setTransactionSuccessful()
            return true
        } finally {
            database.endTransaction()
        }
    }

    fun setBookmarked(context: Context, phoneKey: String, bookmarked: Boolean): Boolean {
        val values = ContentValues().apply {
            put("is_bookmarked", if (bookmarked) 1 else 0)
        }
        return db(context).update("callers", values, "phone_key = ?", arrayOf(phoneKey)) > 0
    }

    fun getBookmarks(context: Context): List<CallerEntry> {
        val results = mutableListOf<CallerEntry>()
        db(context).rawQuery(
            "SELECT phone_key, raw_phone, name, photo_url, is_bookmarked FROM callers WHERE is_bookmarked = 1 ORDER BY name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                results.add(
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
        return results
    }

    fun delete(context: Context, phoneKey: String): Boolean {
        return db(context).delete("callers", "phone_key = ?", arrayOf(phoneKey)) > 0
    }

    fun lookup(context: Context, rawNumber: String?): CallerEntry? {
        if (rawNumber.isNullOrBlank()) return null
        val key = normalize(rawNumber)
        if (key.isEmpty()) return null

        db(context).rawQuery(
            "SELECT phone_key, raw_phone, name, photo_url, is_bookmarked FROM callers WHERE phone_key = ? LIMIT 1",
            arrayOf(key)
        ).use { c ->
            return if (c.moveToFirst()) {
                CallerEntry(
                    phoneKey = c.getString(0),
                    rawPhone = c.getString(1),
                    name = c.getString(2),
                    photoUrl = c.getString(3) ?: "",
                    isBookmarked = c.getInt(4) == 1
                )
            } else null
        }
    }

    fun searchMultiWordPaged(
        context: Context,
        query: String,
        page: Int,
        pageSize: Int = 20
    ): Pair<List<CallerEntry>, Int> {
        val raw = query.trim()
        if (raw.isEmpty()) return emptyList<CallerEntry>() to 0

        val tokens = raw.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList<CallerEntry>() to 0

        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        for (token in tokens) {
            val digits = token.replace(Regex("[^0-9]"), "")
            if (digits.isNotEmpty()) {
                clauses.add("(LOWER(name) LIKE ? OR raw_phone LIKE ? OR phone_key LIKE ?)")
                args.add("%$token%")
                args.add("%$digits%")
                args.add("%$digits%")
            } else {
                clauses.add("(LOWER(name) LIKE ? OR LOWER(raw_phone) LIKE ?)")
                args.add("%$token%")
                args.add("%$token%")
            }
        }

        val whereSql = clauses.joinToString(" AND ")
        val totalCount = db(context).rawQuery(
            "SELECT COUNT(*) FROM callers WHERE $whereSql",
            args.toTypedArray()
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

        val safePage = page.coerceAtLeast(0)
        val offset = safePage * pageSize

        val sql = """
            SELECT phone_key, raw_phone, name, photo_url, is_bookmarked
            FROM callers
            WHERE $whereSql
            ORDER BY is_bookmarked DESC, name ASC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val pagedArgs = args + listOf(pageSize.toString(), offset.toString())
        val results = mutableListOf<CallerEntry>()
        db(context).rawQuery(sql, pagedArgs.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                results.add(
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
        return results to totalCount
    }

    fun count(context: Context): Int {
        db(context).rawQuery("SELECT COUNT(*) FROM callers", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }
}
