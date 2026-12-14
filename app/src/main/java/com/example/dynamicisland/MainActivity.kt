package com.example.dynamicisland

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())

    private val features = listOf(
        "notif" to "Thông báo",
        "media" to "Nhạc (sóng nhạc, tiến trình, điều khiển)",
        "call" to "Cuộc gọi đến / đang gọi",
        "live" to "Hẹn giờ & hoạt động trực tiếp (điều hướng, tải xuống…)",
        "charge" to "Sạc & pin yếu",
        "bt" to "Bluetooth kết nối / ngắt",
        "mode" to "Chuông/Im lặng, Chế độ máy bay, Không làm phiền"
    )

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("island", Context.MODE_PRIVATE)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        col.addView(TextView(this).apply {
            text = "Dynamic Island"
            textSize = 26f
            gravity = Gravity.START
        })
        status = TextView(this).apply {
            textSize = 14f
            setPadding(0, dp(12), 0, dp(12))
        }
        col.addView(status)

        fun button(label: String, action: () -> Unit) {
            col.addView(Button(this).apply {
                text = label
                isAllCaps = false
                setOnClickListener { action() }
            })
        }

        button("1. Bật dịch vụ trợ năng (Dynamic Island)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        button("2. Cấp quyền đọc thông báo") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        button("3. Tắt tối ưu pin cho app") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        button("4. Cấp quyền Bluetooth (để hiện tên tai nghe)") {
            if (Build.VERSION.SDK_INT >= 31) {
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
            }
        }

        col.addView(TextView(this).apply { text = "\nThử nghiệm"; textSize = 16f })
        button("Thử thông báo") {
            ctl()?.flash(
                IslandItem(
                    "notif", Kind.NOTIF, icon = packageManager.getApplicationIcon(packageName),
                    title = "Tin nhắn mới", text = "Xin chào từ Dynamic Island!"
                )
            )
        }
        button("Thử hẹn giờ 30 giây (thu gọn + bong bóng)") {
            ctl()?.let { c ->
                c.upsert(
                    IslandItem(
                        "demo_timer", Kind.TIMER,
                        icon = packageManager.getApplicationIcon(packageName),
                        title = "Hẹn giờ", text = "Còn lại",
                        chronoBase = SystemClock.elapsedRealtime() + 30_000, chronoDown = true
                    ),
                    true
                )
                handler.postDelayed({ c.remove("demo_timer") }, 30_000)
            }
        }
        button("Thử cuộc gọi đến") {
            ctl()?.let { c ->
                c.upsert(
                    IslandItem(
                        "demo_call", Kind.CALL,
                        icon = packageManager.getApplicationIcon(packageName),
                        title = "Nguyễn Văn A", text = "Cuộc gọi đến",
                        accent = 0xFF30D158.toInt(), sticky = true,
                        actions = listOf(
                            IslandAction("Từ chối", 0xFFFF453A.toInt()) { c.remove("demo_call") },
                            IslandAction("Trả lời", 0xFF30D158.toInt()) { c.remove("demo_call") }
                        )
                    ),
                    true
                )
                handler.postDelayed({ c.remove("demo_call") }, 10_000)
            }
        }

        col.addView(TextView(this).apply { text = "\nBật / tắt tính năng"; textSize = 16f })
        features.forEach { (key, label) ->
            col.addView(Switch(this).apply {
                text = label
                isChecked = prefs.getBoolean("f_$key", true)
                setPadding(0, dp(8), 0, dp(8))
                setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("f_$key", on).apply() }
            })
        }

        col.addView(TextView(this).apply { text = "\nTinh chỉnh cho khớp lỗ camera"; textSize = 16f })
        seek(col, prefs, "Vị trí dọc (dp từ mép trên)", "top", 0, 60, 10)
        seek(col, prefs, "Độ rộng vùng lỗ camera (dp)", "cw", 20, 120, 44)
        seek(col, prefs, "Chiều cao đảo (dp)", "ch", 24, 50, 34)

        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun ctl(): IslandController? {
        val c = IslandBus.controller
        if (c == null) Toast.makeText(this, "Hãy bật dịch vụ trợ năng trước", Toast.LENGTH_SHORT).show()
        return c
    }

    private fun seek(
        parent: LinearLayout, prefs: SharedPreferences,
        label: String, key: String, min: Int, max: Int, def: Int
    ) {
        val value = prefs.getInt(key, def)
        val tv = TextView(this).apply { text = "$label: $value"; setPadding(0, dp(10), 0, 0) }
        val sb = SeekBar(this).apply {
            this.max = max - min
            progress = value - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    tv.text = "$label: ${p + min}"
                    prefs.edit().putInt(key, p + min).apply()
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        parent.addView(tv)
        parent.addView(sb)
    }

    override fun onResume() {
        super.onResume()
        status.text = (if (isEnabled("enabled_accessibility_services")) "✅" else "❌") + " Trợ năng\n" +
            (if (isEnabled("enabled_notification_listeners")) "✅" else "❌") + " Đọc thông báo"
    }

    private fun isEnabled(setting: String): Boolean =
        (Settings.Secure.getString(contentResolver, setting) ?: "").contains(packageName)
}
