package dev.islandcode.phone

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** The setup screen: link to the PC, turn on the two permissions, start a timer. */
class MainActivity : Activity() {

    private lateinit var pcStatus: TextView
    private lateinit var permStatus: TextView
    private lateinit var addressBox: EditText
    private lateinit var codeBox: EditText
    private val listener: () -> Unit = { refresh() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(text: String, size: Float, color: Int): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        setPadding(0, dp(8), 0, dp(4))
    }

    private fun button(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun input(hint: String, value: String): EditText = EditText(this).apply {
        setHint(hint)
        setText(value)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_TEXT
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad + dp(24), pad, pad)
        }

        col.addView(label("IslandCode", 28f, Color.WHITE))
        col.addView(label("A little island at the top of your phone: music, messages, charging, timers and Claude on your PC.", 14f, Color.LTGRAY))

        col.addView(label("1. Link to your PC", 18f, Color.WHITE))
        col.addView(label("On the PC open IslandCode, ••• menu, turn on Phone link. Type the address and code it shows. PC and phone must be on the same Wi-Fi.", 13f, Color.LTGRAY))
        addressBox = input("PC address (for example 192.168.1.5)", PcLink.address(this))
        codeBox = input("Code", PcLink.code(this))
        col.addView(addressBox)
        col.addView(codeBox)
        col.addView(button("Save and connect") {
            PcLink.save(this, addressBox.text.toString(), codeBox.text.toString())
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
            refresh()
        })
        pcStatus = label("", 14f, Color.WHITE)
        col.addView(pcStatus)

        col.addView(label("2. Permissions", 18f, Color.WHITE))
        permStatus = label("", 14f, Color.WHITE)
        col.addView(permStatus)
        col.addView(button("Allow notification access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        col.addView(button("Turn on the island (Accessibility)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        col.addView(label("If a switch is greyed out: open App info, tap the three dots, choose Allow restricted settings, then try again.", 12f, Color.GRAY))
        col.addView(button("Open App info") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })

        col.addView(label("3. Timer", 18f, Color.WHITE))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (min in intArrayOf(5, 10, 25)) {
            row.addView(button("$min min") { IslandState.startTimer(min) })
        }
        row.addView(button("Stop") { IslandState.stopTimer() })
        col.addView(row)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0D12"))
            addView(col)
        })
    }

    override fun onStart() {
        super.onStart()
        PcLink.start(this)
        IslandState.listen(listener)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        IslandState.unlisten(listener)
        super.onStop()
    }

    private fun enabled(setting: String): Boolean {
        val s = Settings.Secure.getString(contentResolver, setting) ?: return false
        return s.contains(packageName)
    }

    private fun refresh() {
        pcStatus.text = when {
            IslandState.pcConnected -> "Connected to " + IslandState.pcName.ifEmpty { "your PC" }
            PcLink.address(this).isNotEmpty() -> "Connecting to ${PcLink.address(this)} ..."
            else -> "PC not set up yet"
        }
        val notif = enabled(Settings.Secure.ENABLED_NOTIFICATION_LISTENERS)
        val island = enabled(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        permStatus.text = (if (notif) "Notification access: on" else "Notification access: off") +
            "\n" + (if (island) "Island (Accessibility): on" else "Island (Accessibility): off")
    }
}
