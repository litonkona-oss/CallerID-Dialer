package com.nazmultech.callerid

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class CallerEntry(
    val phoneKey: String,
    val rawPhone: String,
    val name: String
)

class CallerSqliteHelper(context: Context) :
    SQLiteOpenHelper(context, "caller_data.db", null, 2) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE callers (
                phone_key TEXT PRIMARY KEY,
                raw_phone TEXT NOT NULL,
                name TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_callers_name ON callers(name)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS callers")
        onCreate(db)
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

    fun importFromText(context: Context, content: String, replaceExisting: Boolean = true): Int {
        val database = db(context)
        var imported = 0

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
                            val values = ContentValues().apply {
                                put("phone_key", key)
                                put("raw_phone", rawPhone)
                                put("name", name)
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

    fun upsert(context: Context, rawPhone: String, name: String): Boolean {
        val cleanPhone = rawPhone.trim()
        val cleanName = name.trim()
        val key = normalize(cleanPhone)
        if (key.isEmpty() || cleanName.isEmpty()) return false

        val values = ContentValues().apply {
            put("phone_key", key)
            put("raw_phone", cleanPhone)
            put("name", cleanName)
        }
        val rowId = db(context).insertWithOnConflict(
            "callers",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
        return rowId != -1L
    }

    fun update(context: Context, oldPhoneKey: String, newRawPhone: String, newName: String): Boolean {
        val cleanPhone = newRawPhone.trim()
        val cleanName = newName.trim()
        val newKey = normalize(cleanPhone)
        if (newKey.isEmpty() || cleanName.isEmpty()) return false

        val database = db(context)
        database.beginTransaction()
        try {
            if (oldPhoneKey != newKey) {
                database.delete("callers", "phone_key = ?", arrayOf(oldPhoneKey))
            }
            val values = ContentValues().apply {
                put("phone_key", newKey)
                put("raw_phone", cleanPhone)
                put("name", cleanName)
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

    fun delete(context: Context, phoneKey: String): Boolean {
        val deleted = db(context).delete("callers", "phone_key = ?", arrayOf(phoneKey))
        return deleted > 0
    }

    fun lookup(context: Context, rawNumber: String?): String? {
        if (rawNumber.isNullOrBlank()) return null
        val key = normalize(rawNumber)
        if (key.isEmpty()) return null

        val cursor = db(context).rawQuery(
            "SELECT name FROM callers WHERE phone_key = ? LIMIT 1",
            arrayOf(key)
        )
        cursor.use {
            return if (it.moveToFirst()) it.getString(0) else null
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
            SELECT phone_key, raw_phone, name
            FROM callers
            WHERE ${clauses.joinToString(" AND ")}
            ORDER BY name ASC
            LIMIT 100
        """.trimIndent()

        val results = mutableListOf<CallerEntry>()
        val cursor = db(context).rawQuery(sql, args.toTypedArray())
        cursor.use {
            while (it.moveToNext()) {
                results.add(
                    CallerEntry(
                        phoneKey = it.getString(0),
                        rawPhone = it.getString(1),
                        name = it.getString(2)
                    )
                )
            }
        }
        return results
    }

    fun count(context: Context): Int {
        val cursor = db(context).rawQuery("SELECT COUNT(*) FROM callers", null)
        cursor.use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }
}
