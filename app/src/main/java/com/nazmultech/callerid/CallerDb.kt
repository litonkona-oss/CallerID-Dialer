package com.nazmultech.callerid

import android.content.Context
import android.content.SharedPreferences

object CallerDb {
    private const val PREF_NAME = "caller_db_prefs"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun normalize(raw: String): String {
        val digits = raw.replace(Regex("[^0-9]"), "")
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun importFromLines(context: Context, content: String): Int {
        val editor = prefs(context).edit()
        editor.clear()
        var count = 0
        content.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.contains("~")) {
                val parts = trimmed.split("~", limit = 2)
                if (parts.size == 2) {
                    val key = normalize(parts[0])
                    val name = parts[1].trim()
                    if (key.isNotEmpty() && name.isNotEmpty()) {
                        editor.putString(key, name)
                        count++
                    }
                }
            }
        }
        editor.apply()
        return count
    }

    fun lookup(context: Context, rawNumber: String?): String? {
        if (rawNumber.isNullOrBlank()) return null
        val key = normalize(rawNumber)
        return prefs(context).getString(key, null)
    }

    fun search(context: Context, query: String): List<Pair<String, String>> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val qDigits = q.replace(Regex("[^0-9]"), "")

        return prefs(context).all.entries
            .mapNotNull { (k, v) ->
                val name = v as? String ?: return@mapNotNull null
                val nameMatch = name.lowercase().contains(q)
                val numMatch = qDigits.isNotEmpty() && k.contains(qDigits)
                if (nameMatch || numMatch) k to name else null
            }
            .sortedBy { it.second }
            .take(50)
    }

    fun count(context: Context): Int = prefs(context).all.size
}
