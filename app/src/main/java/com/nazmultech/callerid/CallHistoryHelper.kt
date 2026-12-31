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
    val timeLabel: String
)

object CallHistoryHelper {

    fun loadRecent(context: Context, limit: Int = 50): List<CallHistoryItem> {
        val list = mutableListOf<CallHistoryItem>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE
        )

        val cursor = try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )
        } catch (_: SecurityException) {
            null
        }

        cursor?.use { c ->
            val idIdx = c.getColumnIndex(CallLog.Calls._ID)
            val numIdx = c.getColumnIndex(CallLog.Calls.NUMBER)
            val nameIdx = c.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val typeIdx = c.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = c.getColumnIndex(CallLog.Calls.DATE)

            val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

            while (c.moveToNext() && list.size < limit) {
                val id = if (idIdx >= 0) c.getLong(idIdx) else -1L
                val number = if (numIdx >= 0) c.getString(numIdx).orEmpty() else ""
                val cachedName = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
                val typeCode = if (typeIdx >= 0) c.getInt(typeIdx) else 0
                val dateMs = if (dateIdx >= 0) c.getLong(dateIdx) else 0L

                val dbName = CallerDb.lookup(context, number)?.name.orEmpty()
                val resolvedName = when {
                    dbName.isNotBlank() -> dbName
                    cachedName.isNotBlank() -> cachedName
                    number.isNotBlank() -> number
                    else -> "Unknown"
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
                        timeLabel = timeLabel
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
