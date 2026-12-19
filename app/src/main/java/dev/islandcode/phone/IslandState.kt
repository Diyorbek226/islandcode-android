package dev.islandcode.phone

import android.media.session.MediaController
import android.os.Handler
import android.os.Looper

/** Everything the island can show. Updated by the services, read by the island view (always on the main thread). */
object IslandState {
    data class Media(val title: String, val artist: String, val pkg: String, val playing: Boolean)
    data class Permission(val id: String, val tool: String, val text: String, val detail: String)

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()

    // music
    var media: Media? = null
        private set
    var controller: MediaController? = null

    // unread messages per app (package name -> count)
    val unread = linkedMapOf<String, Int>()

    // battery
    var batteryLevel = -1
        private set
    var charging = false
        private set
    var chargeFlashUntil = 0L
        private set

    // timer
    var timerEnd = 0L
        private set
    var timerTotal = 0L
        private set

    // Claude on the PC
    var pcConnected = false
        private set
    var pcName = ""
    var claudeWorking = false
        private set
    var claudeStarted = 0L
        private set
    var claudeText = ""
        private set
    var claudeDoneUntil = 0L
        private set
    val permissions = mutableListOf<Permission>()
    var limit5h = -1
        private set
    var limitWeek = -1
        private set

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    fun changed() { main.post { listeners.toList().forEach { it() } } }

    fun setMedia(m: Media?) { if (m != media) { media = m; changed() } }
    fun setUnread(map: Map<String, Int>) { if (map != unread) { unread.clear(); unread.putAll(map); changed() } }

    fun setBattery(level: Int, isCharging: Boolean) {
        val plugged = isCharging && !charging && batteryLevel >= 0
        batteryLevel = level; charging = isCharging
        if (plugged) chargeFlashUntil = System.currentTimeMillis() + 4000 // just plugged in: show it for a moment
        changed()
    }

    fun startTimer(minutes: Int) { timerTotal = minutes * 60_000L; timerEnd = System.currentTimeMillis() + timerTotal; changed() }
    fun stopTimer() { timerEnd = 0L; changed() }

    fun setPc(connected: Boolean, name: String = pcName) {
        if (connected != pcConnected || name != pcName) {
            pcConnected = connected; pcName = name
            if (!connected) { claudeWorking = false; permissions.clear() }
            changed()
        }
    }
    fun claudeActivity(text: String, started: Long) {
        claudeWorking = true; claudeText = text
        claudeStarted = if (started > 0) started else (if (claudeStarted > 0) claudeStarted else System.currentTimeMillis())
        changed()
    }
    fun claudeDone(text: String) {
        claudeWorking = false; claudeText = text; claudeStarted = 0L
        claudeDoneUntil = System.currentTimeMillis() + 6000
        changed()
    }
    fun addPermission(p: Permission) { if (permissions.none { it.id == p.id }) { permissions += p; changed() } }
    fun removePermission(id: String) { if (permissions.removeAll { it.id == id }) changed() }
    fun setLimits(fiveHour: Int, week: Int) { limit5h = fiveHour; limitWeek = week; changed() }
}
