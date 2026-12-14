package com.example.dynamicisland

import android.graphics.drawable.Drawable

enum class Kind(val priority: Int) {
    CALL(4), TIMER(3), LIVE(2), MEDIA(1), NOTIF(0), SYSTEM(0)
}

class IslandAction(val label: String, val color: Int, val run: () -> Unit)

class IslandItem(
    val key: String,
    val kind: Kind,
    var icon: Drawable? = null,
    var title: CharSequence? = null,
    var text: CharSequence? = null,
    var accent: Int = 0xFFFF9F0A.toInt(),
    var tint: Int? = null,
    var chronoBase: Long = 0L,
    var chronoDown: Boolean = false,
    var progress: Float = -1f,
    var progressProvider: (() -> Float)? = null,
    var playing: Boolean = false,
    var sticky: Boolean = false,
    var durationMs: Long = 4500,
    var actions: List<IslandAction> = emptyList(),
    var onPrev: (() -> Unit)? = null,
    var onToggle: (() -> Unit)? = null,
    var onNext: (() -> Unit)? = null,
    var onClick: (() -> Unit)? = null
) {
    fun iconCopy(): Drawable? = icon?.constantState?.newDrawable()?.mutate() ?: icon
}
