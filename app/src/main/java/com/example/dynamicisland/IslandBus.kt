package com.example.dynamicisland

import android.content.Context

/** Cầu nối giữa các service (cùng process). */
object IslandBus {
    @Volatile
    var controller: IslandController? = null
}

fun Context.featureOn(key: String): Boolean =
    getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean("f_$key", true)
