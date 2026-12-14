package com.example.dynamicisland

import android.app.Notification
import android.content.ComponentName
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationListener : NotificationListenerService() {

    private val handler = Handler(Looper.getMainLooper())
    private val controllers = mutableMapOf<MediaController, MediaController.Callback>()
    private var lastTrack: String? = null
    private var msm: MediaSessionManager? = null

    private val removeMedia = Runnable {
        IslandBus.controller?.remove("media")
        lastTrack = null
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list -> bind(list) }

    // ------------------------------------------------------------ media

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val m = getSystemService(MediaSessionManager::class.java)
            msm = m
            val cn = ComponentName(this, IslandNotificationListener::class.java)
            m.addOnActiveSessionsChangedListener(sessionsListener, cn)
            bind(m.getActiveSessions(cn))
        } catch (_: Exception) {}
    }

    override fun onListenerDisconnected() {
        try { msm?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {}
        unbindAll()
        super.onListenerDisconnected()
    }

    private fun unbindAll() {
        controllers.forEach { (c, cb) -> try { c.unregisterCallback(cb) } catch (_: Exception) {} }
        controllers.clear()
    }

    private fun bind(list: List<MediaController>?) {
        unbindAll()
        list?.forEach { c ->
            val cb = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) = refreshMedia()
                override fun onPlaybackStateChanged(state: PlaybackState?) = refreshMedia()
                override fun onSessionDestroyed() = refreshMedia()
            }
            c.registerCallback(cb)
            controllers[c] = cb
        }
        refreshMedia()
    }

    private fun refreshMedia() {
        if (!featureOn("media")) return
        val list = controllers.keys.toList()
        val c = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull {
                it.metadata != null && it.playbackState?.state == PlaybackState.STATE_PAUSED
            }
        val m = c?.metadata
        val title = m?.getString(MediaMetadata.METADATA_KEY_TITLE)
        if (c == null || m == null || title == null) {
            scheduleMediaRemoval()
            return
        }
        val artist = m.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        if (playing) handler.removeCallbacks(removeMedia) else scheduleMediaRemoval()

        val art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val icon: Drawable? = if (art != null) BitmapDrawable(resources, art) else appIcon(c.packageName)

        val trackKey = "${c.packageName}|$title|$artist"
        val announce = playing && trackKey != lastTrack
        if (playing) lastTrack = trackKey

        val item = IslandItem(
            key = "media", kind = Kind.MEDIA, icon = icon,
            title = title, text = artist,
            accent = 0xFFFF375F.toInt(), playing = playing, durationMs = 3500,
            onPrev = { c.transportControls.skipToPrevious() },
            onToggle = { if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play() },
            onNext = { c.transportControls.skipToNext() },
            onClick = { try { c.sessionActivity?.send() } catch (_: Exception) {} }
        )
        item.progressProvider = {
            val st = c.playbackState
            val dur = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            if (st == null || dur <= 0L) {
                -1f
            } else {
                var pos = st.position
                if (st.state == PlaybackState.STATE_PLAYING) {
                    pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
                }
                (pos.toFloat() / dur).coerceIn(0f, 1f)
            }
        }
        IslandBus.controller?.upsert(item, announce)
    }

    private fun scheduleMediaRemoval() {
        handler.removeCallbacks(removeMedia)
        handler.postDelayed(removeMedia, 20_000)
    }

    // ---------------------------------------------------- notifications

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        val ctl = IslandBus.controller ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val pkg = sbn.packageName
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        val isCall = n.category == Notification.CATEGORY_CALL
        val showChrono = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
        val countDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
        val pMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val pVal = extras.getInt(Notification.EXTRA_PROGRESS)
        val indet = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
        val progress = if (pMax > 0 && !indet) pVal.toFloat() / pMax else -1f

        var base = 0L
        if (showChrono) {
            val now = System.currentTimeMillis()
            val w = n.`when`
            base = if (countDown) SystemClock.elapsedRealtime() + (w - now)
            else SystemClock.elapsedRealtime() - (now - w)
        }

        val click: () -> Unit = { try { n.contentIntent?.send() } catch (_: Exception) {} }
        val icon = appIcon(pkg)

        when {
            isCall -> {
                if (!featureOn("call")) return
                val callType = extras.getInt("android.callType", 0)
                val incoming = callType == 1 || (callType == 0 && !showChrono)
                ctl.upsert(
                    IslandItem(
                        key = "call:${sbn.key}", kind = Kind.CALL, icon = icon,
                        title = title, text = text, accent = 0xFF30D158.toInt(),
                        chronoBase = base, chronoDown = countDown,
                        sticky = incoming, actions = mapActions(n, true), onClick = click
                    ),
                    incoming
                )
            }
            n.category == Notification.CATEGORY_TRANSPORT -> return
            ongoing -> {
                if (!featureOn("live")) return
                val isClock = pkg.contains("clock", ignoreCase = true)
                val live = showChrono || progress >= 0f ||
                    n.category == Notification.CATEGORY_NAVIGATION ||
                    n.category == Notification.CATEGORY_PROGRESS
                if (!isClock && !live) return
                if (title.isNullOrBlank() && text.isNullOrBlank()) return
                ctl.upsert(
                    IslandItem(
                        key = "live:${sbn.key}",
                        kind = if (isClock) Kind.TIMER else Kind.LIVE,
                        icon = icon, title = title, text = text,
                        accent = if (isClock) 0xFFFF9F0A.toInt() else 0xFF0A84FF.toInt(),
                        chronoBase = base, chronoDown = countDown, progress = progress,
                        actions = mapActions(n, false), onClick = click
                    ),
                    false
                )
            }
            else -> {
                if (!featureOn("notif")) return
                if (title.isNullOrBlank() && text.isNullOrBlank()) return
                ctl.flash(
                    IslandItem(
                        key = "notif", kind = Kind.NOTIF, icon = icon,
                        title = title, text = text, onClick = click
                    )
                )
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        IslandBus.controller?.remove("call:${sbn.key}")
        IslandBus.controller?.remove("live:${sbn.key}")
    }

    private fun mapActions(n: Notification, call: Boolean): List<IslandAction> {
        val acts: Array<Notification.Action> = n.actions ?: emptyArray()
        val red = Regex(
            "(decline|reject|hang|end|dismiss|stop|cancel|từ chối|kết thúc|cúp|dừng|hủy|tắt)",
            RegexOption.IGNORE_CASE
        )
        return acts
            .filter { it.actionIntent != null && it.remoteInputs == null }
            .take(3)
            .map { a ->
                val label = a.title?.toString() ?: ""
                val color = when {
                    red.containsMatchIn(label) -> 0xFFFF453A.toInt()
                    call -> 0xFF30D158.toInt()
                    else -> 0xFF3A3A3C.toInt()
                }
                IslandAction(label, color) {
                    try { a.actionIntent.send() } catch (_: Exception) {}
                }
            }
    }

    private fun appIcon(pkg: String): Drawable? =
        try { packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }
}
