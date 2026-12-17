package io.github.dp_sys.multifolderftp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class FtpSettings(
    val port: Int = 2121,
    val passivePorts: String = "50000-50100",
    val username: String = "ftp",
    val password: String = "ftp",
    val anonymousEnabled: Boolean = false
) {
    fun validate(): String? {
        if (port !in 1..65535) return "FTP port must be between 1 and 65535."
        val bounds = passivePorts.split('-')
        if (bounds.size != 2) return "Passive ports must be written as start-end."
        val start = bounds[0].toIntOrNull() ?: return "Invalid passive port range."
        val end = bounds[1].toIntOrNull() ?: return "Invalid passive port range."
        if (start !in 1024..65535 || end !in start..65535) {
            return "Passive ports must be an ascending range between 1024 and 65535."
        }
        if (port in start..end) return "The FTP port cannot be inside the passive port range."
        if (username.isBlank() || username.any { it.code < 0x20 }) return "Enter a valid username."
        if (username.equals("anonymous", ignoreCase = true)) return "The username 'anonymous' is reserved for anonymous access."
        if (password.isEmpty()) return "Password cannot be empty."
        return null
    }

    fun passiveStart(): Int = passivePorts.substringBefore('-').toInt()
    fun passiveEnd(): Int = passivePorts.substringAfter('-').toInt()
}

data class FtpSettingsDraft(
    val port: String,
    val passivePorts: String,
    val username: String,
    val password: String,
    val anonymousEnabled: Boolean
)

class AppSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("multi_folder_ftp", Context.MODE_PRIVATE)

    fun loadSettings(): FtpSettings {
        val username = preferences.getString("username", "ftp") ?: "ftp"
        val storedPassword = preferences.getString("password", "ftp") ?: "ftp"
        val password = if (username == "ftp" && storedPassword == "change-me") {
            preferences.edit().putString("password", "ftp").apply()
            "ftp"
        } else {
            storedPassword
        }
        return FtpSettings(
            port = preferences.getInt("port", 2121),
            passivePorts = preferences.getString("passive_ports", "50000-50100") ?: "50000-50100",
            username = username,
            password = password,
            anonymousEnabled = preferences.getBoolean("anonymous_enabled", false)
        )
    }

    fun loadSettingsDraft(): FtpSettingsDraft {
        val settings = loadSettings()
        return FtpSettingsDraft(
            port = preferences.getString("draft_port", null) ?: settings.port.toString(),
            passivePorts = preferences.getString("draft_passive_ports", null) ?: settings.passivePorts,
            username = preferences.getString("draft_username", null) ?: settings.username,
            password = preferences.getString("draft_password", null) ?: settings.password,
            anonymousEnabled = preferences.getBoolean("draft_anonymous_enabled", settings.anonymousEnabled)
        )
    }

    fun saveSettingsDraft(draft: FtpSettingsDraft) {
        preferences.edit()
            .putString("draft_port", draft.port)
            .putString("draft_passive_ports", draft.passivePorts)
            .putString("draft_username", draft.username)
            .putString("draft_password", draft.password)
            .putBoolean("draft_anonymous_enabled", draft.anonymousEnabled)
            .apply()
    }

    fun saveSettings(settings: FtpSettings) {
        preferences.edit()
            .putInt("port", settings.port)
            .putString("passive_ports", settings.passivePorts)
            .putString("username", settings.username)
            .putString("password", settings.password)
            .putBoolean("anonymous_enabled", settings.anonymousEnabled)
            .remove("draft_port")
            .remove("draft_passive_ports")
            .remove("draft_username")
            .remove("draft_password")
            .remove("draft_anonymous_enabled")
            .apply()
    }

    fun loadFolders(): List<SharedFolder> {
        val json = preferences.getString("shared_folders", "[]") ?: "[]"
        val array = JSONArray(json)
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            SharedFolder(
                name = item.getString("name"),
                treeUri = item.getString("treeUri"),
                readOnly = item.optBoolean("readOnly", false),
                filePath = item.optString("filePath", "").takeIf(String::isNotBlank)
            )
        }
    }

    fun saveFolders(folders: List<SharedFolder>) {
        val array = JSONArray()
        folders.forEach { folder ->
            array.put(
                JSONObject()
                    .put("name", folder.name)
                    .put("treeUri", folder.treeUri)
                    .put("readOnly", folder.readOnly)
                    .put("filePath", folder.filePath)
            )
        }
        preferences.edit().putString("shared_folders", array.toString()).apply()
    }

    fun loadState(): String = preferences.getString("service_state", FtpServerService.STATE_STOPPED)
        ?: FtpServerService.STATE_STOPPED

    fun setState(state: String) {
        preferences.edit().putString("service_state", state).apply()
    }

    fun loadError(): String? = preferences.getString("service_error", null)

    fun setError(error: String?) {
        preferences.edit().putString("service_error", error).apply()
    }
}
