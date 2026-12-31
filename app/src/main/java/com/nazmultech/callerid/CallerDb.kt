package com.nazmultech.callerid

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class CallerEntry(
    val phoneKey: String,
    val rawPhone: String,
    val name: String,
    val isBookmarked: Boolean = false
)

class CallerSqliteHelper(context: Context) :
    SQLiteOpenHelper(context, "caller_data.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE callers (
                phone_key TEXT PRIMARY KEY,
                raw_phone TEXT NOT NULL,
                name TEXT NOT NULL,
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
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_callers_bookmark ON callers(is_bookmarked)")
            } catch (_: Exception) {
                db.execSQL("DROP TABLE IF EXISTS callers")
                onCreate(db)
            }
        }
    }
}

object CallerDb {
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

    fun ensureBundledAssetsImported(context: Context): Int {
        if (count(context) > 0) return 0
        return try {
            val text = context.assets.open("caller_data.txt")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            importFromText(context, text, replaceExisting = false)
        } catch (_: Exception) {
            0
        }
    }

    fun importFromText(context: Context, content: String, replaceExisting: Boolean = true): Int {
        val database = db(context)
        var imported = 0

        val existingBookmarks = mutableSetOf<String>()
        if (replaceExisting) {
            database.rawQuery("SELECT phone_key FROM callers WHERE is_bookmarked = 1", null).use { c ->
                while (c.moveToNext()) existingBookmarks.add(c.getString(0))
            }
        }

        database.beginTransaction()
        try {
            if (replaceExisting) {
                database.delete("callers", null, null)
            }
            content.lineSequence().forEach { line ->
                val trimmed = line.trim()
                if (trimmed.contains("~")) {
                    val parts = trimmed.split("~", limit = 2)
                    if (parts.size == 2) {
                        val rawPhone = parts[0].trim()
                        val key = normalize(rawPhone)
                        val name = parts[1].trim()
                        if (key.isNotEmpty() && name.isNotEmpty()) {
                            val bookmarkFlag = if (existingBookmarks.contains(key)) 1 else 0
                            val values = ContentValues().apply {
                                put("phone_key", key)
                                put("raw_phone", rawPhone)
                                put("name", name)
                                put("is_bookmarked", bookmarkFlag)
                            }
                            database.insertWithOnConflict(
                                "callers",
                                null,
                                values,
                                SQLiteDatabase.CONFLICT_REPLACE
                            )
                            imported++
                        }
                    }
                }
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        return imported
    }

    fun upsert(context: Context, rawPhone: String, name: String, bookmark: Boolean = false): Boolean {
        val cleanPhone = rawPhone.trim()
        val cleanName = name.trim()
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
            put("is_bookmarked", existingFlag)
        }
        return db(context).insertWithOnConflict(
            "callers",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        ) != -1L
    }

    fun update(context: Context, oldPhoneKey: String, newRawPhone: String, newName: String): Boolean {
        val cleanPhone = newRawPhone.trim()
        val cleanName = newName.trim()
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
            "SELECT phone_key, raw_phone, name, is_bookmarked FROM callers WHERE is_bookmarked = 1 ORDER BY name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                results.add(
                    CallerEntry(
                        phoneKey = c.getString(0),
                        rawPhone = c.getString(1),
                        name = c.getString(2),
                        isBookmarked = c.getInt(3) == 1
                    )
                )
            }
        }
        return results
    }

    fun delete(context: Context, phoneKey: String): Boolean {
        return db(context).delete("callers", "phone_key = ?", arrayOf(phoneKey)) > 0
    }

    fun lookup(context: Context, rawNumber: String?): String? {
        if (rawNumber.isNullOrBlank()) return null
        val key = normalize(rawNumber)
        if (key.isEmpty()) return null

        db(context).rawQuery(
            "SELECT name FROM callers WHERE phone_key = ? LIMIT 1",
            arrayOf(key)
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun searchMultiWord(context: Context, query: String): List<CallerEntry> {
        val raw = query.trim()
        if (raw.isEmpty()) return emptyList()

        val tokens = raw.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()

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

        val sql = """
            SELECT phone_key, raw_phone, name, is_bookmarked
            FROM callers
            WHERE ${clauses.joinToString(" AND ")}
            ORDER BY is_bookmarked DESC, name ASC
            LIMIT 100
        """.trimIndent()

        val results = mutableListOf<CallerEntry>()
        db(context).rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                results.add(
                    CallerEntry(
                        phoneKey = c.getString(0),
                        rawPhone = c.getString(1),
                        name = c.getString(2),
                        isBookmarked = c.getInt(3) == 1
                    )
                )
            }
        }
        return results
    }

    fun count(context: Context): Int {
        db(context).rawQuery("SELECT COUNT(*) FROM callers", null).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }
}
