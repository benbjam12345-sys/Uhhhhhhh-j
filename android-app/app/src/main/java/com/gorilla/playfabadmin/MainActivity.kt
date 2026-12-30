package com.gorilla.playfabadmin

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 12, 12)
    private val panel = Color.rgb(25, 25, 25)
    private val red = Color.rgb(235, 35, 45)
    private var apiRoot = BuildConfig.ADMIN_API_ROOT.trim().trimEnd('/')
    private var ticket = ""
    private var myId = ""
    private var role = "player"
    private var selectedId = ""
    private var selectedName = ""
    private lateinit var root: LinearLayout
    private lateinit var searchField: EditText
    private lateinit var resultsBox: LinearLayout
    private lateinit var selectedLabel: TextView
    private lateinit var reasonField: EditText
    private lateinit var hoursField: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        showPinGate()
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun page() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(24))
            setBackgroundColor(bg)
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun text(value: String, size: Float = 15f, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(Color.WHITE)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(6))
        }

    private fun field(hintText: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText =
        EditText(this).apply {
            hint = hintText
            setText(value)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            inputType = type
            textSize = 16f
            setSingleLine(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(panel)
            layoutParams = LinearLayout.LayoutParams(-1, dp(52)).apply { bottomMargin = dp(10) }
        }

    private fun btn(value: String, action: () -> Unit): Button =
        Button(this).apply {
            text = value
            setTextColor(Color.WHITE)
            setBackgroundColor(red)
            isAllCaps = false
            textSize = 15f
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(-1, dp(50)).apply { bottomMargin = dp(9) }
        }

    private fun header(subtitle: String) {
        root.addView(text("SPRING CLEANING ADMIN", 22f, true))
        root.addView(text(subtitle, 14f))
        root.addView(View(this).apply { setBackgroundColor(red) },
            LinearLayout.LayoutParams(-1, dp(2)).apply { topMargin = dp(4); bottomMargin = dp(12) })
    }

    private fun normalizePin(value: String): String =
        value.trim().lowercase().replace(Regex("\\s+"), " ")

    private fun showPinGate() {
        ticket = ""
        selectedId = ""
        selectedName = ""
        page()
        header("Owner access")
        root.addView(text("Enter the owner passcode to open player moderation.", 14f))
        val pinField = field("Owner passcode")
        pinField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        root.addView(pinField)
        root.addView(btn("UNLOCK ADMIN APP") {
            val pin = normalizePin(pinField.text.toString())
            if (pin != "ben b jammy") {
                alert("Incorrect owner passcode.")
            } else {
                connectWithPin(pin)
            }
        })
        if (apiRoot.isBlank()) {
            root.addView(text("Admin service is not connected in this build yet. The passcode opens the interface, but live player search and moderation require the backend to be deployed and its URL added to the build.", 12f))
        } else {
            root.addView(text("Private owner console · backend connection enabled", 12f))
        }
    }

    private fun connectWithPin(pin: String) {
        if (apiRoot.isBlank()) {
            ticket = ""
            myId = "Not connected"
            role = "owner"
            showDashboard()
            alert("Passcode accepted. The admin interface is open, but live player data is unavailable because this APK has no deployed backend URL configured yet.")
            return
        }
        runTask("Unlocking admin…") {
            val data = post("$apiRoot/api/admin/login", JSONObject().put("pin", pin), null)
            ticket = data.optString("token")
            myId = data.optString("playFabId", "Owner")
            role = data.optString("role", "owner")
            if (ticket.isBlank() || role != "owner") error("The admin server did not return a valid owner session.")
            runOnUiThread { showDashboard() }
        }
    }

    private fun showDashboard() {
        page()
        header(if (ticket.isBlank()) "Owner console · backend disconnected" else "Signed in as OWNER")
        root.addView(text(if (ticket.isBlank()) "Passcode accepted locally; this APK is not connected to live PlayFab data." else "Owner PlayFab ID: $myId", 13f))
        root.addView(text("Search by in-game username or PlayFab ID", 14f, true))
        searchField = field("Enter username or PlayFab ID"); root.addView(searchField)
        root.addView(btn("Search players", ::searchPlayers))
        resultsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(resultsBox)
        selectedLabel = text("Select a player from the results.", 14f, true).apply {
            setPadding(dp(12), dp(12), dp(12), dp(12)); setBackgroundColor(panel)
        }
        root.addView(selectedLabel)
        root.addView(text("Ban reason (required; up to 140 characters)", 14f, true))
        reasonField = field("Reason for moderation"); reasonField.setSingleLine(false); reasonField.maxLines = 2; root.addView(reasonField)
        root.addView(text("Timed ban duration in hours", 14f, true))
        hoursField = field("Example: 24 = one day", "24", InputType.TYPE_CLASS_NUMBER); root.addView(hoursField)
        root.addView(btn("BAN FOR ENTERED HOURS", ::timedBan))
        root.addView(btn("PERMANENT BAN", ::permanentBan))
        root.addView(btn("UNBAN SELECTED PLAYER", ::unbanPlayer))
        if (role == "owner") root.addView(btn("GIVE ADMIN TO SELECTED PLAYER", ::giveAdmin))
        root.addView(btn("Lock app", ::showPinGate))
        root.addView(text("Username search works only after your trusted game server registers the canonical in-game name.", 12f))
    }

    private fun searchPlayers() {
        val query = searchField.text.toString().trim()
        if (query.length < 2) { alert("Enter at least two characters."); return }
        runTask("Searching…") {
            val data = backend("/api/players/search", JSONObject().put("query", query))
            val arr = data.optJSONArray("players") ?: JSONArray()
            runOnUiThread {
                resultsBox.removeAllViews()
                selectedId = ""
                selectedName = ""
                selectedLabel.text = "Select a player from the results."
                if (arr.length() == 0) {
                    resultsBox.addView(text("No match found. Check the exact username or PlayFab ID.", 13f))
                } else {
                    for (i in 0 until arr.length()) {
                        val p = arr.getJSONObject(i)
                        val id = p.optString("playFabId")
                        val name = p.optString("gameUsername").takeIf { it.isNotBlank() && it != "null" }
                            ?: p.optString("displayName").takeIf { it.isNotBlank() && it != "null" }
                            ?: "Unknown player"
                        val tag = if (p.optBoolean("isAdmin")) " • ADMIN" else ""
                        resultsBox.addView(btn("$name$tag\n$id") {
                            selectedId = id
                            selectedName = name
                            selectedLabel.text = "Selected: $name\nPlayFab ID: $id\nRole: ${if (p.optBoolean("isAdmin")) "admin" else "player"}"
                        })
                    }
                }
            }
        }
    }

    private fun giveAdmin() {
        val id = selectedId
        if (id.isBlank()) { alert("Search for and select a player first."); return }
        confirm("Give Admin", "Give admin permissions to $selectedName ($id)?") {
            runTask("Granting admin…") {
                backend("/api/players/grant-admin", JSONObject().put("playFabId", id))
                runOnUiThread { info("Admin permission was granted to the selected PlayFab account.") }
            }
        }
    }

    private fun timedBan() {
        val id = selectedId
        val hours = hoursField.text.toString().trim().toIntOrNull()
        val reason = reasonField.text.toString().trim()
        if (id.isBlank()) { alert("Search for and select a player first."); return }
        if (hours == null || hours < 1 || hours > 87600) { alert("Enter a whole number from 1 to 87600 hours."); return }
        if (reason.isBlank() || reason.length > 140) { alert("Enter a reason between 1 and 140 characters."); return }
        confirm("Confirm timed ban", "Ban $selectedName for $hours hour(s)?\nReason: $reason") {
            runTask("Applying timed ban…") {
                backend("/api/players/ban", JSONObject().put("playFabId", id).put("durationHours", hours).put("reason", reason))
                runOnUiThread { info("Timed ban request succeeded.") }
            }
        }
    }

    private fun permanentBan() {
        val id = selectedId
        val reason = reasonField.text.toString().trim()
        if (id.isBlank()) { alert("Search for and select a player first."); return }
        if (reason.isBlank() || reason.length > 140) { alert("Enter a reason between 1 and 140 characters."); return }
        confirm("PERMANENT BAN", "Permanently ban $selectedName?\nThis ban has no expiry.\nReason: $reason") {
            runTask("Applying permanent ban…") {
                backend("/api/players/permanent-ban", JSONObject().put("playFabId", id).put("reason", reason))
                runOnUiThread { info("Permanent ban request succeeded.") }
            }
        }
    }

    private fun unbanPlayer() {
        val id = selectedId
        if (id.isBlank()) { alert("Search for and select a player first."); return }
        confirm("Confirm unban", "Are you sure you want to unban $selectedName?\nThis will revoke all active PlayFab bans for this player.") {
            runTask("Removing ban…") {
                backend("/api/players/unban", JSONObject().put("playFabId", id))
                runOnUiThread { info("Unban request succeeded.") }
            }
        }
    }

    private fun backend(path: String, body: JSONObject): JSONObject {
        if (apiRoot.isBlank()) throw IllegalStateException("Live search/moderation is not connected. The admin backend must be deployed and its URL configured in this APK.")
        if (ticket.isBlank()) throw IllegalStateException("There is no active owner session. Lock and unlock the app again after the backend is configured.")
        return post("$apiRoot$path", body, ticket)
    }

    private fun post(urlText: String, body: JSONObject, bearer: String?): JSONObject {
        val conn = URL(urlText).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            if (!bearer.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $bearer")
            conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.use { BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText() } ?: "{}"
            val json = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) throw RuntimeException(json.optString("errorMessage", json.optString("error", "Request failed ($code).")))
            return json
        } finally { conn.disconnect() }
    }

    private fun runTask(message: String, work: () -> Unit) {
        Thread {
            try { work() }
            catch (e: Exception) { runOnUiThread { alert(e.message ?: "$message failed.") } }
        }.start()
    }

    private fun confirm(title: String, message: String, yes: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setNegativeButton("Cancel", null).setPositiveButton("Confirm") { _, _ -> yes() }.show()
    }

    private fun alert(message: String) {
        AlertDialog.Builder(this).setTitle("Project Ultra Admin").setMessage(message).setPositiveButton("OK", null).show()
    }

    private fun info(message: String) = alert(message)
}
