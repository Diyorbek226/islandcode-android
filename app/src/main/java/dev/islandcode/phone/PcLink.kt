package dev.islandcode.phone

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The link to IslandCode on your PC (same Wi-Fi): a live stream of what Claude Code is doing, and a way to answer its
 * permission requests. Turn on "Phone link" in IslandCode on the PC (••• menu) to get the address and code.
 */
object PcLink {
    private const val PORT = 47822
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false

    fun prefs(ctx: Context) = ctx.getSharedPreferences("pc", Context.MODE_PRIVATE)
    fun address(ctx: Context) = prefs(ctx).getString("address", "") ?: ""
    fun code(ctx: Context) = prefs(ctx).getString("code", "") ?: ""

    fun save(ctx: Context, address: String, code: String) {
        prefs(ctx).edit().putString("address", address.trim()).putString("code", code.trim()).apply()
        restart(ctx)
    }

    private fun base(ctx: Context): String? {
        val a = address(ctx); if (a.isEmpty() || code(ctx).isEmpty()) return null
        return if (a.contains(":")) "http://$a" else "http://$a:$PORT"
    }

    fun start(ctx: Context) {
        if (running) return
        running = true
        val app = ctx.applicationContext
        thread = Thread {
            var wait = 2000L
            while (running) {
                val b = base(app)
                if (b == null) { IslandState.setPc(false); sleep(3000); continue }
                try {
                    val conn = URL("$b/events?code=" + URLEncoder.encode(code(app), "UTF-8")).openConnection() as HttpURLConnection
                    conn.connectTimeout = 5000; conn.readTimeout = 60000 // the PC pings every 20 s
                    if (conn.responseCode != 200) { IslandState.setPc(false); conn.disconnect(); sleep(wait); wait = minOf(wait * 2, 30000); continue }
                    wait = 2000L
                    BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { r ->
                        while (running) {
                            val line = r.readLine() ?: break
                            if (line.startsWith("data: ")) handle(line.substring(6))
                        }
                    }
                    conn.disconnect()
                } catch (_: Exception) {}
                IslandState.setPc(false)
                if (running) { sleep(wait); wait = minOf(wait * 2, 30000) }
            }
        }.apply { isDaemon = true; name = "pc-link"; start() }
    }

    fun stop() { running = false; thread?.interrupt(); thread = null; IslandState.setPc(false) }
    fun restart(ctx: Context) { stop(); start(ctx) }

    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }

    private fun handle(json: String) {
        val m = try { JSONObject(json) } catch (_: Exception) { return }
        when (m.optString("type")) {
            "hello" -> IslandState.setPc(true, m.optString("pc"))
            "activity" -> { IslandState.setPc(true); IslandState.claudeActivity(describe(m), m.optLong("started", 0)) }
            "done" -> if (!m.optBoolean("replay")) IslandState.claudeDone(m.optString("detail").ifEmpty { "Claude finished" }.take(140))
            "attention" -> IslandState.claudeActivity(m.optString("text", "Claude needs you"), 0)
            "permission" -> IslandState.addPermission(IslandState.Permission(m.optString("id"), m.optString("tool"), m.optString("text"), m.optString("detail")))
            "permission-cancel", "permission-resolved" -> IslandState.removePermission(m.optString("id"))
            "limits" -> {
                val l = m.optJSONObject("limits") ?: return
                IslandState.setLimits(l.optJSONObject("five_hour")?.optInt("used", -1) ?: -1, l.optJSONObject("seven_day")?.optInt("used", -1) ?: -1)
            }
        }
    }

    private fun describe(m: JSONObject): String {
        val verb = when (m.optString("verb")) { "edit" -> "Editing"; "read" -> "Reading"; "run" -> "Running"; "search" -> "Searching"; "write" -> "Writing"; "web" -> "Browsing"; else -> "" }
        val target = m.optString("target")
        return if (verb.isNotEmpty() && target.isNotEmpty()) "$verb $target" else m.optString("text", "Claude is working")
    }

    /** Allow or deny a permission request on the PC (runs in the background). */
    fun decide(ctx: Context, id: String, allow: Boolean) {
        val b = base(ctx) ?: return
        val c = code(ctx)
        IslandState.removePermission(id)
        Thread {
            try {
                val conn = URL("$b/decide?code=" + URLEncoder.encode(c, "UTF-8")).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 5000; conn.readTimeout = 5000
                conn.setRequestProperty("content-type", "application/json")
                conn.outputStream.use { it.write(JSONObject().put("id", id).put("behavior", if (allow) "allow" else "deny").toString().toByteArray()) }
                conn.responseCode; conn.disconnect()
            } catch (_: Exception) {}
        }.start()
    }
}
