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
    private var titleId = ""
    private var apiRoot = ""
    private var ticket = ""
    private var myId = ""
    private var role = "player"
    private var selectedId = ""
    private var selectedName = ""
    private lateinit var root: LinearLayout
    private lateinit var titleField: EditText
    private lateinit var apiField: EditText
    private lateinit var emailField: EditText
    private lateinit var passwordField: EditText
    private lateinit var searchField: EditText
    private lateinit var resultsBox: LinearLayout
    private lateinit var selectedLabel: TextView
    private lateinit var reasonField: EditText
    private lateinit var hoursField: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        titleId = getPreferences(MODE_PRIVATE).getString("title_id", "") ?: ""
        apiRoot = getPreferences(MODE_PRIVATE).getString("api_root", "") ?: ""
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
        root.addView(text("PROJECT ULTRA ADMIN", 22f, true))
        root.addView(text(subtitle, 14f))
        root.addView(View(this).apply { setBackgroundColor(red) },
            LinearLayout.LayoutParams(-1, dp(2)).apply { topMargin = dp(4); bottomMargin = dp(12) })
    }

    private fun normalizePin(value: String): String =
        value.trim().lowercase().replace(Regex("\\s+"), " ").replace("one two three", "1 2 3")

    private fun showPinGate() {
        ticket = ""
        selectedId = ""
        page()
        header("Private PIN required")
        root.addView(text("Enter the access PIN to open Project Ultra Admin.", 14f))
        val pinField = field("Access PIN")
        pinField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        root.addView(pinField)
        root.addView(btn("UNLOCK ADMIN APP") {
            if (normalizePin(pinField.text.toString()) == "ben jammy 1 2 3") {
                showLogin()
            } else {
                alert("Incorrect access PIN.")
            }
        })
        root.addView(text("The PIN is a convenience lock. Real moderation security is enforced by the backend's owner/admin permissions.", 12f))
    }

    private fun showLogin() {
        ticket = ""
        selectedId = ""
        page()
        header("Owner and moderator sign-in")
        root.addView(text("PlayFab Title ID", 14f, true))
        titleField = field("Your game's Title ID", titleId); root.addView(titleField)
        root.addView(text("Backend HTTPS URL", 14f, true))
        apiField = field("https://your-function-app.azurewebsites.net", apiRoot); root.addView(apiField)
        root.addView(text("PlayFab account email", 14f, true))
        emailField = field("Email address", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); root.addView(emailField)
        root.addView(text("Password", 14f, true))
        passwordField = field("PlayFab password", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD); root.addView(passwordField)
        root.addView(btn("Sign in", ::login))
        root.addView(text("The Title Secret Key belongs only on the backend. Never put it in this APK.", 12f))
    }

    private fun login() {
        val title = titleField.text.toString().trim()
        val base = apiField.text.toString().trim().trimEnd('/')
        val email = emailField.text.toString().trim()
        val pass = passwordField.text.toString()
        if (title.isBlank() || base.isBlank() || email.isBlank() || pass.isBlank()) {
            alert("Fill in Title ID, backend URL, email, and password."); return
        }
        if (!base.startsWith("https://")) { alert("Use the HTTPS URL of your deployed backend."); return }
        runTask("Signing in…") {
            val login = post("https://$title.playfabapi.com/Client/LoginWithEmailAddress",
                JSONObject().put("TitleId", title).put("Email", email).put("Password", pass), null)
            val newTicket = login.optString("SessionTicket")
            val newId = login.optString("PlayFabId")
            if (newTicket.isBlank() || newId.isBlank()) error("PlayFab did not return a valid session ticket.")
            titleId = title
            apiRoot = base
            ticket = newTicket
            myId = newId
            getPreferences(MODE_PRIVATE).edit().putString("title_id", titleId).putString("api_root", apiRoot).apply()
            val me = backend("/api/me", JSONObject())
            role = me.optString("role", "player")
            if (role != "owner" && role != "admin") {
                ticket = ""
                error("This account has no admin permissions in the configured backend.")
            }
            runOnUiThread { showDashboard() }
        }
    }

    private fun showDashboard() {
        page()
        header("Signed in as ${role.uppercase()}")
        root.addView(text("Your PlayFab ID: $myId", 13f))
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
        root.addView(btn("PERMANENT BAN", ::permanentBan))\n        root.addView(btn("UNBAN SELECTED PLAYER", ::unbanPlayer))
        if (role == "owner") root.addView(btn("GIVE ADMIN TO SELECTED PLAYER", ::giveAdmin))
        root.addView(btn("Log out", ::showLogin))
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
        confirm("Confirm unban", "Are you sure you want to unban $selectedName?\\nThis will revoke all active PlayFab bans for this player.") {
            runTask("Removing ban…") {
                backend("/api/players/unban", JSONObject().put("playFabId", id))
                runOnUiThread { info("Unban request succeeded.") }
            }
        }
    }

    private fun backend(path: String, body: JSONObject) = post("$apiRoot$path", body, ticket)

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
