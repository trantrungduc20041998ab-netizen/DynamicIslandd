package com.example.dynamicisland

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.accessibility.AccessibilityEvent

class IslandAccessibilityService : AccessibilityService() {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            SystemEvents.handle(c, i)
        }
    }
    private var registered = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        IslandBus.controller = IslandController(this)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, SystemEvents.filter(), Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(receiver, SystemEvents.filter())
            }
            registered = true
        } catch (_: Exception) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (registered) {
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
            registered = false
        }
        IslandBus.controller?.hide()
        IslandBus.controller = null
        super.onDestroy()
    }
}
