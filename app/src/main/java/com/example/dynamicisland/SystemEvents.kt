package com.example.dynamicisland

import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build

object SystemEvents {

    fun filter(): IntentFilter = IntentFilter().apply {
        addAction(Intent.ACTION_POWER_CONNECTED)
        addAction(Intent.ACTION_BATTERY_LOW)
        addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
        addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
    }

    private fun battery(ctx: Context): Int {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        return if (level < 0) 0 else level * 100 / scale
    }

    private fun sys(
        ctx: Context, icon: Int, accent: Int, title: String, text: String, progress: Float = -1f
    ) = IslandItem(
        key = "sys", kind = Kind.SYSTEM,
        icon = ctx.getDrawable(icon), tint = Color.WHITE, accent = accent,
        title = title, text = text, progress = progress, durationMs = 3000
    )

    @Suppress("DEPRECATION")
    private fun device(i: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33)
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else
            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    fun handle(ctx: Context, i: Intent) {
        val ctl = IslandBus.controller ?: return
        when (i.action) {
            Intent.ACTION_POWER_CONNECTED -> if (ctx.featureOn("charge")) {
                val pct = battery(ctx)
                ctl.flash(
                    sys(ctx, android.R.drawable.ic_lock_idle_charging, 0xFF30D158.toInt(),
                        "Đang sạc", "$pct%", pct / 100f)
                )
            }
            Intent.ACTION_BATTERY_LOW -> if (ctx.featureOn("charge")) {
                ctl.flash(
                    sys(ctx, android.R.drawable.ic_lock_idle_low_battery, 0xFFFF453A.toInt(),
                        "Pin yếu", "${battery(ctx)}% còn lại", battery(ctx) / 100f)
                )
            }
            BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> if (ctx.featureOn("bt")) {
                val connected = i.action == BluetoothDevice.ACTION_ACL_CONNECTED
                val name = try { device(i)?.name } catch (e: SecurityException) { null }
                    ?: "Thiết bị Bluetooth"
                ctl.flash(
                    sys(ctx, android.R.drawable.stat_sys_data_bluetooth,
                        if (connected) 0xFF0A84FF.toInt() else 0xFF636366.toInt(),
                        name, if (connected) "Đã kết nối" else "Đã ngắt kết nối")
                )
            }
            AudioManager.RINGER_MODE_CHANGED_ACTION -> if (ctx.featureOn("mode")) {
                val am = ctx.getSystemService(AudioManager::class.java)
                when (am.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> ctl.flash(
                        sys(ctx, android.R.drawable.ic_lock_silent_mode, 0xFFFF453A.toInt(), "Im lặng", "Chuông đã tắt"))
                    AudioManager.RINGER_MODE_VIBRATE -> ctl.flash(
                        sys(ctx, android.R.drawable.ic_lock_silent_mode, 0xFFFF9F0A.toInt(), "Rung", "Chỉ rung"))
                    else -> ctl.flash(
                        sys(ctx, android.R.drawable.ic_lock_silent_mode_off, 0xFF30D158.toInt(), "Chuông", "Chuông đã bật"))
                }
            }
            Intent.ACTION_AIRPLANE_MODE_CHANGED -> if (ctx.featureOn("mode")) {
                val on = i.getBooleanExtra("state", false)
                ctl.flash(
                    sys(ctx,
                        if (on) android.R.drawable.ic_lock_airplane_mode else android.R.drawable.ic_lock_airplane_mode_off,
                        if (on) 0xFFFF9F0A.toInt() else 0xFF636366.toInt(),
                        "Chế độ máy bay", if (on) "Bật" else "Tắt")
                )
            }
            NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> if (ctx.featureOn("mode")) {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                val on = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
                ctl.flash(
                    sys(ctx, android.R.drawable.ic_lock_silent_mode,
                        if (on) 0xFF5E5CE6.toInt() else 0xFF636366.toInt(),
                        "Không làm phiền", if (on) "Bật" else "Tắt")
                )
            }
        }
    }
}
