package dev.islandcode.phone

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Draws the island at the top of the screen. It only draws; it does not read the screen.
 * Shows (most important first): Claude permission request, Claude working, Claude done,
 * charging, timer, music, unread messages.
 */
class IslandService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var pill: LinearLayout? = null
    private var icon: ImageView? = null
    private var line1: TextView? = null
    private var line2: TextView? = null
    private var buttons: LinearLayout? = null
    private var lastKey = ""

    private val listener: () -> Unit = { render() }
    private val tick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 1000)
        }
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent != null) readBattery(intent)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        teardown()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        buildPill()
        PcLink.start(this)
        IslandState.listen(listener)
        val sticky = registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (sticky != null) readBattery(sticky)
        handler.post(tick)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        handler.removeCallbacks(tick)
        IslandState.unlisten(listener)
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        val p = pill
        if (p != null) {
            try { wm?.removeView(p) } catch (_: Exception) {}
        }
        pill = null
        lastKey = ""
    }

    private fun readBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        IslandState.setBattery(if (level >= 0 && scale > 0) level * 100 / scale else -1, plugged)
    }

    private fun buildPill() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(22).toFloat()
            }
            visibility = View.GONE
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val ic = ImageView(this).apply {
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(10) }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val t1 = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            maxWidth = dp(240)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        }
        val t2 = TextView(this).apply {
            setTextColor(Color.LTGRAY)
            textSize = 12f
            maxWidth = dp(240)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(t1)
        texts.addView(t2)
        top.addView(ic)
        top.addView(texts)
        val btns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        root.addView(top)
        root.addView(btns)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = dp(6)
        wm?.addView(root, lp)

        pill = root
        icon = ic
        line1 = t1
        line2 = t2
        buttons = btns
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun textButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        minHeight = 0
        minimumHeight = 0
        setOnClickListener { onClick() }
    }

    private fun iconButton(res: Int, onClick: () -> Unit): ImageView = ImageView(this).apply {
        setImageResource(res)
        setColorFilter(Color.WHITE)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnClickListener { onClick() }
    }

    private fun render() {
        val p = pill ?: return
        val now = System.currentTimeMillis()
        val media = IslandState.media
        val perm = IslandState.permissions.firstOrNull()

        var key = ""
        var ic = R.drawable.ic_spark
        var t1 = ""
        var t2 = ""

        when {
            perm != null -> {
                key = "perm:" + perm.id
                t1 = perm.text.ifEmpty { "Claude needs permission" }
                t2 = perm.detail
            }
            IslandState.claudeWorking -> {
                key = "work"
                t1 = IslandState.claudeText.ifEmpty { "Claude is working" }
                t2 = if (IslandState.claudeStarted > 0) fmt(now - IslandState.claudeStarted) else ""
            }
            now < IslandState.claudeDoneUntil -> {
                key = "done"
                t1 = IslandState.claudeText.ifEmpty { "Claude finished" }
            }
            IslandState.charging && now < IslandState.chargeFlashUntil -> {
                key = "charge"
                ic = R.drawable.ic_bolt
                t1 = "Charging " + IslandState.batteryLevel + "%"
            }
            IslandState.timerEnd > now -> {
                key = "timer"
                ic = R.drawable.ic_timer
                t1 = fmt(IslandState.timerEnd - now)
                t2 = "Timer"
            }
            media != null -> {
                key = "media:" + media.playing
                ic = R.drawable.ic_music
                t1 = media.title.ifEmpty { "Playing" }
                t2 = media.artist
            }
            IslandState.unread.isNotEmpty() -> {
                key = "msg"
                ic = R.drawable.ic_launcher
                val n = IslandState.unread.values.sum()
                t1 = if (n == 1) "1 new message" else "$n new messages"
            }
            else -> {
                if (p.visibility != View.GONE) p.visibility = View.GONE
                lastKey = ""
                return
            }
        }

        icon?.setImageResource(ic)
        line1?.text = t1
        line2?.text = t2
        line2?.visibility = if (t2.isEmpty()) View.GONE else View.VISIBLE

        // rebuild the buttons only when the mode changes, so a tap is never lost
        if (key != lastKey) {
            lastKey = key
            val b = buttons
            if (b != null) {
                b.removeAllViews()
                if (perm != null) {
                    b.addView(textButton("Allow") { PcLink.decide(this, perm.id, true) })
                    b.addView(textButton("Deny") { PcLink.decide(this, perm.id, false) })
                } else if (key.startsWith("media")) {
                    val playing = media?.playing == true
                    b.addView(iconButton(R.drawable.ic_prev) { IslandState.controller?.transportControls?.skipToPrevious() })
                    b.addView(iconButton(if (playing) R.drawable.ic_pause else R.drawable.ic_play) {
                        val tc = IslandState.controller?.transportControls
                        if (IslandState.media?.playing == true) tc?.pause() else tc?.play()
                    })
                    b.addView(iconButton(R.drawable.ic_next) { IslandState.controller?.transportControls?.skipToNext() })
                }
                b.visibility = if (b.childCount == 0) View.GONE else View.VISIBLE
            }
        }
        if (p.visibility != View.VISIBLE) p.visibility = View.VISIBLE
    }
}
