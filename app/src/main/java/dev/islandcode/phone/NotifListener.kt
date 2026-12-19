package dev.islandcode.phone

import android.app.Notification
import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Music now playing (any app: Spotify, YouTube Music, Telegram, Instagram…) and unread message counts for
 * messaging apps. Android only gives these to an app you've allowed under "Notification access".
 */
class NotifListener : NotificationListenerService() {

    companion object {
        /** messaging and social apps whose notifications count as unread messages */
        val MESSAGING = setOf(
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", "com.instagram.android",
            "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "com.discord", "org.thoughtcrime.securesms",
            "com.viber.voip", "com.snapchat.android", "com.twitter.android", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.google.android.gm", "com.microsoft.teams", "com.slack", "com.tencent.mm", "jp.naver.line.android"
        )
    }

    private var sessions: MediaSessionManager? = null
    private var watched: MediaController? = null
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publishMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publishMedia()
        override fun onSessionDestroyed() { pickSession() }
    }
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { pickSession() }

    override fun onListenerConnected() {
        recount()
        sessions = getSystemService(MediaSessionManager::class.java)
        try {
            sessions?.addOnActiveSessionsChangedListener(sessionsChanged, ComponentName(this, NotifListener::class.java))
        } catch (_: SecurityException) {}
        pickSession()
    }

    override fun onListenerDisconnected() {
        try { sessions?.removeOnActiveSessionsChangedListener(sessionsChanged) } catch (_: Exception) {}
        watched?.unregisterCallback(callback); watched = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = recount()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recount()

    /** unread = the messaging notifications still in the shade (group summaries are not counted twice) */
    private fun recount() {
        val counts = linkedMapOf<String, Int>()
        val list = try { activeNotifications } catch (_: Exception) { null } ?: return
        for (n in list) {
            if (n.packageName !in MESSAGING) continue
            val notif = n.notification
            if (notif.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (notif.flags and Notification.FLAG_ONGOING_EVENT != 0) continue
            val inThread = notif.extras?.getParcelableArray(Notification.EXTRA_MESSAGES)?.size ?: 1
            counts[n.packageName] = (counts[n.packageName] ?: 0) + maxOf(1, inThread)
        }
        IslandState.setUnread(counts)
    }

    /** the player that's playing (or the most recent one) */
    private fun pickSession() {
        val list = try { sessions?.getActiveSessions(ComponentName(this, NotifListener::class.java)) } catch (_: SecurityException) { null } ?: emptyList()
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken != watched?.sessionToken) {
            watched?.unregisterCallback(callback)
            watched = best
            best?.registerCallback(callback)
        }
        IslandState.controller = best
        publishMedia()
    }

    private fun publishMedia() {
        val c = watched
        if (c == null) { IslandState.setMedia(null); return }
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        if (title.isEmpty() && !playing) { IslandState.setMedia(null); return }
        IslandState.setMedia(IslandState.Media(title, artist, c.packageName, playing))
    }
}
