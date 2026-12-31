package com.nazmultech.callerid

import android.content.Intent
import android.telecom.Call
import android.telecom.InCallService

class MyInCallService : InCallService() {

    companion object {
        var instance: MyInCallService? = null
        var currentCall: Call? = null
        var onCallStateChanged: ((Call?) -> Unit)? = null
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            super.onStateChanged(call, state)
            onCallStateChanged?.invoke(call)
            if (state == Call.STATE_DISCONNECTED) {
                currentCall = null
                onCallStateChanged?.invoke(null)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance == this) {
            instance = null
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        currentCall = call
        call.registerCallback(callback)

        val number = call.details.handle?.schemeSpecificPart ?: "Unknown"
        val matchedName = CallerDb.lookup(this, number) ?: "Unknown Caller"

        val intent = Intent(this, CallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("caller_number", number)
            putExtra("caller_name", matchedName)
        }
        startActivity(intent)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callback)
        if (currentCall == call) {
            currentCall = null
            onCallStateChanged?.invoke(null)
        }
    }
}
