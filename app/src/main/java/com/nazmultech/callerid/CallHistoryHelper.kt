package com.nazmultech.callerid

import android.content.ContentUris
import android.content.Context
import android.provider.CallLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class HistoryItem(
    val id: Long,
    val number: String,
    val resolvedName: String,
    val typeLabel: String,
    val timeLabel: String
)

object CallHistoryHelper {

    fun loadRecent(context: Context, limit: Int = 50): List<HistoryItem> {
        val list = mutableListOf<HistoryItem>()
        val fmt = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())

        val cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(
                CallLog.Calls._ID,
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE
            ),
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        ) ?: return emptyList()

        cursor.use {
            val idIdx = it.getColumnIndex(CallLog.Calls._ID)
            val numIdx = it.getColumnIndex(CallLog.Calls.NUMBER)
            val cachedIdx = it.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val typeIdx = it.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = it.getColumnIndex(CallLog.Calls.DATE)

            while (it.moveToNext() && list.size < limit) {
                val id = if (idIdx >= 0) it.getLong(idIdx) else -1L
                val number = if (numIdx >= 0) (it.getString(numIdx) ?: "Unknown") else "Unknown"
                val cached = if (cachedIdx >= 0) it.getString(cachedIdx) else null
                val type = if (typeIdx >= 0) it.getInt(typeIdx) else 0
                val dateMs = if (dateIdx >= 0) it.getLong(dateIdx) else 0L

                val name = CallerDb.lookup(context, number)
                    ?: cached?.takeIf { s -> s.isNotBlank() }
                    ?: "Unknown Caller"

                val typeLabel = when (type) {
                    CallLog.Calls.INCOMING_TYPE -> "Incoming"
                    CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
                    CallLog.Calls.MISSED_TYPE -> "Missed"
                    CallLog.Calls.REJECTED_TYPE -> "Rejected"
                    else -> "Call"
                }

                list.add(
                    HistoryItem(
                        id = id,
                        number = number,
                        resolvedName = name,
                        typeLabel = typeLabel,
                        timeLabel = if (dateMs > 0) fmt.format(Date(dateMs)) else ""
                    )
                )
            }
        }
        return list
    }

    fun deleteEntry(context: Context, id: Long): Boolean {
        if (id < 0) return false
        val uri = ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, id)
        return context.contentResolver.delete(uri, null, null) > 0
    }
}
