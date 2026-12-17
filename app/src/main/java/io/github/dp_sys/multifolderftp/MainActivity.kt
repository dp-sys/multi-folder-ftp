package io.github.dp_sys.multifolderftp

import android.Manifest
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.net.Inet6Address
import java.net.NetworkInterface

class MainActivity : ComponentActivity() {
    private val settingsStore by lazy { AppSettingsStore(this) }
    private lateinit var portInput: EditText
    private lateinit var passivePortsInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var statusText: TextView
    private lateinit var ipAddressesText: TextView
    private lateinit var startStopButton: Button
    private lateinit var saveSettingsButton: Button
    private lateinit var addFolderButton: Button
    private lateinit var addSafFolderButton: Button
    private lateinit var foldersContainer: LinearLayout
    private var waitingForAllFilesAccess = false

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) addSelectedFolder(uri)
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        bindViews()
        loadSettingsIntoViews()
        refreshFolders()
        refreshNetworkAddresses()
        refreshStatus()
        startStopButton.setOnClickListener { toggleServer() }
        saveSettingsButton.setOnClickListener { saveSettings(showConfirmation = true) }
        addFolderButton.setOnClickListener { beginAllStorageFolderPicker() }
        addSafFolderButton.setOnClickListener { folderPicker.launch(null) }
        requestNotificationPermissionIfNeeded()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(FtpServerService.ACTION_STATUS_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(statusReceiver, filter)
        }
    }

    override fun onStop() {
        unregisterReceiver(statusReceiver)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (waitingForAllFilesAccess) {
            waitingForAllFilesAccess = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()) {
                showStorageVolumePicker()
            } else {
                Toast.makeText(this, "All-files access was not enabled. Use the Android folder picker for a specific folder.", Toast.LENGTH_LONG).show()
            }
        }
        refreshNetworkAddresses()
        refreshStatus()
    }

    private fun bindViews() {
        portInput = findViewById(R.id.portInput)
        passivePortsInput = findViewById(R.id.passivePortsInput)
        usernameInput = findViewById(R.id.usernameInput)
        passwordInput = findViewById(R.id.passwordInput)
        statusText = findViewById(R.id.statusText)
        ipAddressesText = findViewById(R.id.ipAddressesText)
        startStopButton = findViewById(R.id.startStopButton)
        saveSettingsButton = findViewById(R.id.saveSettingsButton)
        addFolderButton = findViewById(R.id.addFolderButton)
        addSafFolderButton = findViewById(R.id.addSafFolderButton)
        foldersContainer = findViewById(R.id.foldersContainer)
    }

    private fun loadSettingsIntoViews() {
        val settings = settingsStore.loadSettings()
        portInput.setText(settings.port.toString())
        passivePortsInput.setText(settings.passivePorts)
        usernameInput.setText(settings.username)
        passwordInput.setText(settings.password)
    }

    private fun saveSettings(showConfirmation: Boolean): Boolean {
        val settings = FtpSettings(
            port = portInput.text.toString().toIntOrNull() ?: -1,
            passivePorts = passivePortsInput.text.toString().trim(),
            username = usernameInput.text.toString(),
            password = passwordInput.text.toString()
        )
        val error = settings.validate()
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            return false
        }
        settingsStore.saveSettings(settings)
        refreshNetworkAddresses()
        if (showConfirmation) Toast.makeText(this, "Settings saved.", Toast.LENGTH_SHORT).show()
        return true
    }

    private fun toggleServer() {
        val state = settingsStore.loadState()
        if (state == FtpServerService.STATE_RUNNING || state == FtpServerService.STATE_STARTING) {
            startService(Intent(this, FtpServerService::class.java).setAction(FtpServerService.ACTION_STOP))
            return
        }
        if (!saveSettings(showConfirmation = false)) return
        val intent = Intent(this, FtpServerService::class.java)
        ContextCompat.startForegroundService(this, intent)
        settingsStore.setState(FtpServerService.STATE_STARTING)
        refreshStatus()
    }

    private fun refreshStatus() {
        if (!::statusText.isInitialized) return
        val state = settingsStore.loadState()
        val error = settingsStore.loadError()
        val running = state == FtpServerService.STATE_RUNNING
        val pending = state == FtpServerService.STATE_STARTING
        statusText.text = when {
            running -> "Running"
            pending -> "Starting…"
            state == FtpServerService.STATE_ERROR -> "Error: ${error ?: "FTP server failed."}"
            else -> "Stopped"
        }
        startStopButton.text = if (running || pending) "Stop FTP server" else "Start FTP server"
        val editable = !running && !pending
        portInput.isEnabled = editable
        passivePortsInput.isEnabled = editable
        usernameInput.isEnabled = editable
        passwordInput.isEnabled = editable
        saveSettingsButton.isEnabled = editable
        addFolderButton.isEnabled = editable
        addSafFolderButton.isEnabled = editable
        for (index in 0 until foldersContainer.childCount) {
            setEnabledRecursively(foldersContainer.getChildAt(index), editable)
        }
    }

    private fun setEnabledRecursively(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) setEnabledRecursively(view.getChildAt(index), enabled)
        }
    }

    private fun refreshNetworkAddresses() {
        val addresses = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { network ->
                    network.inetAddresses.toList()
                        .filter { !it.isLoopbackAddress && !it.isAnyLocalAddress }
                        .mapNotNull { address ->
                            val host = address.hostAddress ?: return@mapNotNull null
                            val formatted = if (address is Inet6Address) {
                                "[${host.replace("%", "%25")}]"
                            } else {
                                host
                            }
                            formatted to network.displayName
                        }
                }
                .distinct()
                .sortedBy { it.first }
        } catch (error: Exception) {
            ipAddressesText.text = "Unable to enumerate network addresses: ${error.message ?: "unknown error"}"
            return
        }
        val port = portInput.text?.toString()?.takeIf(String::isNotBlank) ?: "2121"
        ipAddressesText.text = if (addresses.isEmpty()) {
            "No usable network addresses found. Connect to Wi-Fi or enable the phone hotspot."
        } else {
            addresses.joinToString("\n") { (address, interfaceName) ->
                "ftp://$address:$port  ($interfaceName)"
            }
        }
    }

    private fun beginAllStorageFolderPicker() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "Android's all-files access is available on Android 11 and newer. Use the Android folder picker here.", Toast.LENGTH_LONG).show()
            folderPicker.launch(null)
            return
        }
        if (Environment.isExternalStorageManager()) {
            showStorageVolumePicker()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Allow access to all shared storage?")
            .setMessage(
                "Android's file-manager access lets this app browse shared internal storage, SD cards, and USB storage. " +
                    "The FTP login can read and write the folders you choose to share. Android still blocks protected app-data folders."
            )
            .setPositiveButton("Open access settings") { _, _ ->
                waitingForAllFilesAccess = true
                val appSettings = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                try {
                    startActivity(appSettings)
                } catch (_: android.content.ActivityNotFoundException) {
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (_: android.content.ActivityNotFoundException) {
                        waitingForAllFilesAccess = false
                        Toast.makeText(this, "Android storage access settings are unavailable on this device.", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNeutralButton("Use Android folder picker") { _, _ -> folderPicker.launch(null) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showStorageVolumePicker() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !Environment.isExternalStorageManager()) {
            Toast.makeText(this, "Enable all-files access before browsing storage.", Toast.LENGTH_LONG).show()
            return
        }
        val roots = try {
            val storageManager = getSystemService(StorageManager::class.java)
            storageManager.storageVolumes.mapNotNull { volume ->
                if (volume.state != Environment.MEDIA_MOUNTED) return@mapNotNull null
                val directory = volume.directory?.canonicalFile ?: return@mapNotNull null
                if (!directory.isDirectory || !directory.canRead()) return@mapNotNull null
                StorageRoot(volume.getDescription(this).toString(), directory)
            }.distinctBy { it.directory.path }
        } catch (error: Exception) {
            Toast.makeText(this, "Could not list storage volumes: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
            return
        }
        if (roots.isEmpty()) {
            Toast.makeText(this, "No mounted shared-storage volumes were found.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Choose storage")
            .setItems(roots.map { "${it.label}\n${it.directory.path}" }.toTypedArray()) { _, which ->
                showDirectoryPicker(roots[which], roots[which].directory)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDirectoryPicker(root: StorageRoot, current: File) {
        val rootDirectory: File
        val currentDirectory: File
        val entries: List<File>
        try {
            rootDirectory = root.directory.canonicalFile
            currentDirectory = current.canonicalFile
            if (!currentDirectory.toPath().startsWith(rootDirectory.toPath())) {
                Toast.makeText(this, "That folder is outside the selected storage volume.", Toast.LENGTH_LONG).show()
                return
            }
            val childDirectories = currentDirectory.listFiles()
                ?.filter { child ->
                    child.isDirectory && child.canRead() &&
                        child.canonicalFile.toPath().startsWith(rootDirectory.toPath())
                }
                ?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                .orEmpty()
            entries = buildList {
                if (currentDirectory != rootDirectory) add(currentDirectory.parentFile ?: rootDirectory)
                addAll(childDirectories)
            }
        } catch (error: Exception) {
            Toast.makeText(this, "Could not browse this folder: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
            return
        }

        val labels = entries.map { directory ->
            if (directory == currentDirectory.parentFile) "[..]"
            else "[+] ${directory.name}"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("${root.label}\n${currentDirectory.path}")
            .setItems(labels) { _, which ->
                showDirectoryPicker(root, entries[which])
            }
            .setPositiveButton("Share this folder") { _, _ ->
                addFileSystemFolder(currentDirectory)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun addFileSystemFolder(directory: File) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !Environment.isExternalStorageManager()) {
            Toast.makeText(this, "All-files access is required to share a directly browsed folder.", Toast.LENGTH_LONG).show()
            return
        }
        val canonical = try {
            directory.canonicalFile
        } catch (error: Exception) {
            Toast.makeText(this, "Could not access this folder: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
            return
        }
        if (!canonical.isDirectory || !canonical.canRead()) {
            Toast.makeText(this, "This folder is unavailable or cannot be read.", Toast.LENGTH_LONG).show()
            return
        }
        showFolderNameDialog(
            title = "Share folder as",
            initialValue = canonical.name.ifBlank { "Shared storage" }
        ) { name ->
            val folders = settingsStore.loadFolders()
            when {
                !VirtualPathResolver.isValidSharedName(name) -> {
                    Toast.makeText(this, "Use a folder name without path separators or Windows-reserved names and characters.", Toast.LENGTH_LONG).show()
                    false
                }
                folders.any { it.name.equals(name, ignoreCase = true) } -> {
                    Toast.makeText(this, "A shared folder with that name already exists.", Toast.LENGTH_LONG).show()
                    false
                }
                else -> {
                    settingsStore.saveFolders(folders + SharedFolder.fromFilePath(name, canonical.path))
                    refreshFolders()
                    true
                }
            }
        }
    }

    private fun addSelectedFolder(treeUri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (error: SecurityException) {
            Toast.makeText(this, "Could not keep read/write access to the selected folder.", Toast.LENGTH_LONG).show()
            return
        }
        val defaultName = queryFolderName(treeUri)
        showFolderNameDialog(
            title = "Share folder as",
            initialValue = defaultName,
            onConfirm = { name ->
                val folders = settingsStore.loadFolders()
                if (!VirtualPathResolver.isValidSharedName(name)) {
                    Toast.makeText(this, "Use a folder name without path separators or Windows-reserved names and characters.", Toast.LENGTH_LONG).show()
                    false
                } else if (folders.any { it.name.equals(name, ignoreCase = true) }) {
                    Toast.makeText(this, "A shared folder with that name already exists.", Toast.LENGTH_LONG).show()
                    false
                } else {
                    settingsStore.saveFolders(folders + SharedFolder(name, treeUri.toString(), false))
                    refreshFolders()
                    true
                }
            }
        )
    }

    private fun queryFolderName(treeUri: Uri): String {
        return try {
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            val cursor = contentResolver.query(
                documentUri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )
            var name: String? = null
            cursor?.use {
                if (it.moveToFirst()) {
                    name = it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                }
            }
            name?.takeIf { it.isNotBlank() } ?: "Shared folder"
        } catch (_: Exception) {
            "Shared folder"
        }
    }

    private fun showFolderNameDialog(title: String, initialValue: String, onConfirm: (String) -> Boolean) {
        val input = EditText(this).apply { setText(initialValue) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString().trim()
                if (onConfirm(value)) dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun refreshFolders() {
        if (!::foldersContainer.isInitialized) return
        foldersContainer.removeAllViews()
        settingsStore.loadFolders().forEachIndexed { index, folder ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 10, 0, 10)
            }
            val heading = TextView(this).apply {
                text = "/${folder.name}"
                textSize = 17f
            }
            val source = TextView(this).apply {
                text = folder.displayLocation
                textSize = 11f
            }
            val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val readOnly = CheckBox(this).apply {
                text = "Read only"
                isChecked = folder.readOnly
                setOnCheckedChangeListener { _, checked ->
                    replaceFolder(index, folder.copy(readOnly = checked))
                }
            }
            val rename = Button(this).apply {
                text = "Rename"
                setOnClickListener {
                    showFolderNameDialog("Rename shared folder", folder.name) { value ->
                        val folders = settingsStore.loadFolders()
                        val duplicate = folders.withIndex().any {
                            it.index != index && it.value.name.equals(value, ignoreCase = true)
                        }
                        when {
                            !VirtualPathResolver.isValidSharedName(value) -> {
                                Toast.makeText(this@MainActivity, "Invalid shared folder name.", Toast.LENGTH_LONG).show()
                                false
                            }
                            duplicate -> {
                                Toast.makeText(this@MainActivity, "A shared folder with that name already exists.", Toast.LENGTH_LONG).show()
                                false
                            }
                            else -> {
                                replaceFolder(index, folder.copy(name = value))
                                true
                            }
                        }
                    }
                }
            }
            val remove = Button(this).apply {
                text = "Remove"
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setMessage("Stop sharing '${folder.name}'?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Remove") { _, _ ->
                            settingsStore.saveFolders(settingsStore.loadFolders().filterIndexed { i, _ -> i != index })
                            refreshFolders()
                        }
                        .show()
                }
            }
            controls.addView(readOnly, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            controls.addView(rename)
            controls.addView(remove)
            row.addView(heading)
            row.addView(source)
            row.addView(controls)
            foldersContainer.addView(row)
        }
        refreshStatus()
    }

    private fun replaceFolder(index: Int, folder: SharedFolder) {
        val folders = settingsStore.loadFolders().toMutableList()
        if (index !in folders.indices) return
        folders[index] = folder
        settingsStore.saveFolders(folders)
        refreshFolders()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    companion object {
        private const val REQUEST_NOTIFICATIONS = 51
    }

    private data class StorageRoot(val label: String, val directory: File)
}
