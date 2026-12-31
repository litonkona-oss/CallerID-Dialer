package com.nazmultech.callerid

import android.content.Context
import android.provider.CallLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CallHistoryItem(
    val id: Long,
    val number: String,
    val resolvedName: String,
    val typeLabel: String,
    val timeLabel: String,
    val durationSec: Long,
    val dateMs: Long
)

object CallHistoryHelper {

    fun loadRecent(context: Context, limit: Int = 50): List<CallHistoryItem> {
        return queryLogs(
            context = context,
            startMs = null,
            endMs = null,
            minDurationSec = 0L,
            namePart = "",
            limit = limit
        )
    }

    fun loadForNumber(context: Context, targetNumber: String, limit: Int = 200): List<CallHistoryItem> {
        val targetKey = CallerDb.normalize(targetNumber)
        if (targetKey.isEmpty()) return emptyList()

        val allRecent = queryLogs(
            context = context,
            startMs = null,
            endMs = null,
            minDurationSec = 0L,
            namePart = "",
            limit = 2000
        )

        return allRecent
            .filter { CallerDb.normalize(it.number) == targetKey }
            .take(limit)
    }

    fun explore(
        context: Context,
        startMs: Long,
        endMs: Long,
        minDurationSec: Long,
        namePart: String = "",
        limit: Int = 300
    ): List<CallHistoryItem> {
        val safeStart = minOf(startMs, endMs)
        val safeEnd = maxOf(startMs, endMs)
        val safeMinSec = minDurationSec.coerceAtLeast(0L)
        return queryLogs(
            context = context,
            startMs = safeStart,
            endMs = safeEnd,
            minDurationSec = safeMinSec,
            namePart = namePart.trim(),
            limit = limit
        )
    }

    fun formatDuration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        val mins = s / 60L
        val rem = s % 60L
        return String.format(Locale.getDefault(), "%02d:%02d (%ds)", mins, rem, s)
    }

    private fun queryLogs(
        context: Context,
        startMs: Long?,
        endMs: Long?,
        minDurationSec: Long,
        namePart: String,
        limit: Int
    ): List<CallHistoryItem> {
        val list = mutableListOf<CallHistoryItem>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )

        val whereParts = mutableListOf<String>()
        val whereArgs = mutableListOf<String>()

        if (startMs != null && endMs != null) {
            whereParts.add("${CallLog.Calls.DATE} BETWEEN ? AND ?")
            whereArgs.add(startMs.toString())
            whereArgs.add(endMs.toString())
        }
        if (minDurationSec > 0L) {
            whereParts.add("${CallLog.Calls.DURATION} >= ?")
            whereArgs.add(minDurationSec.toString())
        }

        val selection = if (whereParts.isEmpty()) null else whereParts.joinToString(" AND ")
        val selectionArgs = if (whereArgs.isEmpty()) null else whereArgs.toTypedArray()

        val cursor = try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${CallLog.Calls.DATE} DESC"
            )
        } catch (_: SecurityException) {
            null
        }

        val needle = namePart.lowercase(Locale.getDefault())

        cursor?.use { c ->
            val idIdx = c.getColumnIndex(CallLog.Calls._ID)
            val numIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
            val nameIdx = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val typeIdx = c.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = c.getColumnIndex(CallLog.Calls.DATE)
            val durIdx = c.getColumnIndex(CallLog.Calls.DURATION)

            val fmt = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())

            while (c.moveToNext() && list.size < limit) {
                val id = if (idIdx >= 0) c.getLong(idIdx) else -1L
                val number = if (numIdx >= 0) c.getString(numIdx).orEmpty() else ""
                val cachedName = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
                val typeCode = if (typeIdx >= 0) c.getInt(typeIdx) else 0
                val dateMs = if (dateIdx >= 0) c.getLong(dateIdx) else 0L
                val durationSec = if (durIdx >= 0) c.getLong(durIdx) else 0L

                val dbName = CallerDb.lookup(context, number)?.name.orEmpty()
                val resolvedName = when {
                    dbName.isNotBlank() -> dbName
                    cachedName.isNotBlank() -> cachedName
                    number.isNotBlank() -> number
                    else -> "Unknown"
                }

                if (needle.isNotEmpty()) {
                    val matchesName = resolvedName.lowercase(Locale.getDefault()).contains(needle)
                    val matchesDb = dbName.lowercase(Locale.getDefault()).contains(needle)
                    val matchesCached = cachedName.lowercase(Locale.getDefault()).contains(needle)
                    if (!matchesName && !matchesDb && !matchesCached) {
                        continue
                    }
                }

                val typeLabel = when (typeCode) {
                    CallLog.Calls.INCOMING_TYPE -> "INCOMING"
                    CallLog.Calls.OUTGOING_TYPE -> "OUTGOING"
                    CallLog.Calls.MISSED_TYPE -> "MISSED"
                    CallLog.Calls.REJECTED_TYPE -> "REJECTED"
                    else -> "CALL"
                }

                val timeLabel = if (dateMs > 0L) fmt.format(Date(dateMs)) else ""

                list.add(
                    CallHistoryItem(
                        id = id,
                        number = number,
                        resolvedName = resolvedName,
                        typeLabel = typeLabel,
                        timeLabel = timeLabel,
                        durationSec = durationSec,
                        dateMs = dateMs
                    )
                )
            }
        }
        return list
    }

    fun deleteEntry(context: Context, id: Long): Boolean {
        if (id < 0L) return false
        return try {
            context.contentResolver.delete(
                CallLog.Calls.CONTENT_URI,
                "${CallLog.Calls._ID} = ?",
                arrayOf(id.toString())
            ) > 0
        } catch (_: Exception) {
            false
        }
    }
}
