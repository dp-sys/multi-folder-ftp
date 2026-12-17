package io.github.dp_sys.multifolderftp

import android.Manifest
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.method.HideReturnsTransformationMethod
import android.text.method.PasswordTransformationMethod
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ListView
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val settingsStore by lazy { AppSettingsStore(this) }
    private lateinit var portInput: EditText
    private lateinit var passivePortsInput: EditText
    private lateinit var usernameInput: EditText
    private lateinit var passwordInput: EditText
    private lateinit var passwordVisibilityButton: ImageButton
    private lateinit var anonymousAccessCheckbox: CheckBox
    private lateinit var statusText: TextView
    private lateinit var ipAddressesText: TextView
    private lateinit var showAllAddressesButton: Button
    private lateinit var allAddressesText: TextView
    private lateinit var startStopButton: Button
    private lateinit var themeToggleButton: ImageButton
    private lateinit var showQrButton: ImageButton
    private lateinit var serverStatusDot: View
    private lateinit var saveSettingsButton: Button
    private lateinit var addFolderButton: Button
    private lateinit var storageAccessText: TextView
    private lateinit var foldersContainer: LinearLayout
    private var waitingForAllFilesAccess = false
    private var checkStorageAccessOnResume = false
    private var storageAccessPromptShown = false
    private var storageBrowserDialog: AlertDialog? = null
    private var passwordVisible = false
    private var showingDefaultFolders = false

    private val isDarkTheme: Boolean
        get() = getSharedPreferences("appearance", MODE_PRIVATE).getBoolean("dark_theme", false)

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (isDarkTheme) R.style.AppTheme_Dark else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        animateThemeTransitionInIfNeeded()
        applySystemBarInsets()
        bindViews()
        updateThemeToggle()
        loadSettingsIntoViews()
        refreshFolders()
        refreshNetworkAddresses()
        refreshStatus()
        startStopButton.setOnClickListener { toggleServer() }
        saveSettingsButton.setOnClickListener { saveSettings(showConfirmation = true) }
        addFolderButton.setOnClickListener { beginAddingFolder() }
        passwordVisibilityButton.setOnClickListener { togglePasswordVisibility() }
        showAllAddressesButton.setOnClickListener { toggleAllAddresses() }
        themeToggleButton.setOnClickListener {
            themeToggleButton.isEnabled = false
            findViewById<View>(R.id.mainScrollView).animate()
                .alpha(0f)
                .setDuration(THEME_FADE_OUT_MILLIS)
                .withEndAction {
                    getSharedPreferences("appearance", MODE_PRIVATE).edit()
                        .putBoolean("dark_theme", !isDarkTheme)
                        .putBoolean(KEY_THEME_TRANSITION_PENDING, true)
                        .apply()
                    recreate()
                }
                .start()
        }
        showQrButton.setOnClickListener { showAddressQrDialog() }
        val settingsHeader = findViewById<View>(R.id.ftpSettingsHeader)
        val settingsContent = findViewById<View>(R.id.ftpSettingsContent)
        val settingsChevron = findViewById<TextView>(R.id.ftpSettingsChevron)
        val settingsPreferences = getSharedPreferences("appearance", MODE_PRIVATE)
        val settingsExpanded = settingsPreferences.getBoolean("ftp_settings_expanded", false)
        settingsContent.visibility = if (settingsExpanded) View.VISIBLE else View.GONE
        settingsChevron.text = if (settingsExpanded) "−" else "+"
        settingsHeader.setOnClickListener {
            val expanded = settingsContent.visibility != View.VISIBLE
            TransitionManager.beginDelayedTransition(
                settingsHeader.parent as ViewGroup,
                AutoTransition().apply { duration = SETTINGS_TRANSITION_MILLIS }
            )
            settingsContent.visibility = if (expanded) View.VISIBLE else View.GONE
            settingsChevron.text = if (expanded) "−" else "+"
            settingsPreferences.edit().putBoolean("ftp_settings_expanded", expanded).apply()
        }
        attachAutoSaveListeners()
        requestNotificationPermissionIfNeeded()
    }

    private fun animateThemeTransitionInIfNeeded() {
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        if (!preferences.getBoolean(KEY_THEME_TRANSITION_PENDING, false)) return
        preferences.edit().remove(KEY_THEME_TRANSITION_PENDING).apply()
        val content = findViewById<View>(R.id.mainScrollView)
        content.alpha = 0f
        content.post {
            content.animate()
                .alpha(1f)
                .setDuration(THEME_FADE_IN_MILLIS)
                .start()
        }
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
                if (checkStorageAccessOnResume) showStorageBrowser()
            } else {
                Toast.makeText(this, "All-files access was not enabled. Grant it in Android settings to browse storage.", Toast.LENGTH_LONG).show()
            }
            checkStorageAccessOnResume = false
        }
        refreshStorageAccessStatus()
        refreshNetworkAddresses()
        refreshStatus()
        initializeDefaultFoldersIfNeeded()
    }

    private fun bindViews() {
        showQrButton = findViewById(R.id.showQrButton)
        serverStatusDot = findViewById(R.id.serverStatusDot)
        themeToggleButton = findViewById(R.id.themeToggleButton)
        portInput = findViewById(R.id.portInput)
        passivePortsInput = findViewById(R.id.passivePortsInput)
        usernameInput = findViewById(R.id.usernameInput)
        passwordInput = findViewById(R.id.passwordInput)
        passwordVisibilityButton = findViewById(R.id.passwordVisibilityButton)
        anonymousAccessCheckbox = findViewById(R.id.anonymousAccessCheckbox)
        statusText = findViewById(R.id.statusText)
        ipAddressesText = findViewById(R.id.ipAddressesText)
        showAllAddressesButton = findViewById(R.id.showAllAddressesButton)
        allAddressesText = findViewById(R.id.allAddressesText)
        startStopButton = findViewById(R.id.startStopButton)
        saveSettingsButton = findViewById(R.id.saveSettingsButton)
        addFolderButton = findViewById(R.id.addFolderButton)
        storageAccessText = findViewById(R.id.storageAccessText)
        foldersContainer = findViewById(R.id.foldersContainer)
    }

    private fun updateThemeToggle() {
        themeToggleButton.setImageResource(if (isDarkTheme) R.drawable.ic_theme_sun else R.drawable.ic_theme_toggle)
        themeToggleButton.contentDescription = getString(R.string.switch_theme)
    }

    private fun attachAutoSaveListeners() {
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = saveSettingsSilently()
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        }
        portInput.addTextChangedListener(watcher)
        passivePortsInput.addTextChangedListener(watcher)
        usernameInput.addTextChangedListener(watcher)
        passwordInput.addTextChangedListener(watcher)
        anonymousAccessCheckbox.setOnCheckedChangeListener { _, _ -> saveSettingsSilently() }
        portInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) =
                refreshNetworkAddresses()
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
    }

    private fun saveSettingsSilently() {
        val draft = FtpSettingsDraft(
            port = portInput.text.toString(),
            passivePorts = passivePortsInput.text.toString(),
            username = usernameInput.text.toString(),
            password = passwordInput.text.toString(),
            anonymousEnabled = anonymousAccessCheckbox.isChecked
        )
        settingsStore.saveSettingsDraft(draft)
        val settings = FtpSettings(
            port = draft.port.toIntOrNull() ?: return,
            passivePorts = draft.passivePorts.trim(),
            username = draft.username,
            password = draft.password,
            anonymousEnabled = draft.anonymousEnabled
        )
        if (settings.validate() == null) settingsStore.saveSettings(settings)
    }

    private fun initializeDefaultFoldersIfNeeded() {
        if (showingDefaultFolders || Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !Environment.isExternalStorageManager()) return
        val appearance = getSharedPreferences("appearance", MODE_PRIVATE)
        if (appearance.getBoolean("default_storage_added", false)) return
        showingDefaultFolders = true
        try {
            val existing = settingsStore.loadFolders().toMutableList()
            if (existing.isNotEmpty()) {
                appearance.edit().putBoolean("default_storage_added", true).apply()
                return
            }
            val storageManager = getSystemService(StorageManager::class.java)
            val volumes = storageManager.storageVolumes
                .filter { it.state == Environment.MEDIA_MOUNTED }
                .mapNotNull { volume ->
                    val directory = try { volume.directory?.canonicalFile } catch (_: Exception) { null }
                        ?: return@mapNotNull null
                    if (!directory.isDirectory || !directory.canRead()) return@mapNotNull null
                    val name = if (volume.isPrimary) "Internal storage" else volume.getDescription(this).toString()
                    name to directory
                }
                .sortedByDescending { it.first == "Internal storage" }
            if (volumes.isEmpty()) return
            for ((suggestedName, directory) in volumes) {
                var name = suggestedName.replace(Regex("[^A-Za-z0-9 _-]"), " ").trim().ifBlank { "Storage" }
                var suffix = 2
                val baseName = name
                while (existing.any { it.name.equals(name, ignoreCase = true) }) name = "$baseName ${suffix++}"
                if (VirtualPathResolver.isValidSharedName(name)) {
                    existing += SharedFolder.fromFilePath(name, directory.path, readOnly = true)
                }
            }
            if (existing.isNotEmpty()) {
                settingsStore.saveFolders(existing)
                appearance.edit().putBoolean("default_storage_added", true).apply()
                refreshFolders()
            }
        } catch (error: Exception) {
            storageAccessText.text = "Could not add default storage folders: ${error.message ?: "storage unavailable"}"
        } finally {
            showingDefaultFolders = false
        }
    }

    private fun showAddressQrDialog() {
        val address = ipAddressesText.text.toString().trim()
        if (!address.startsWith("ftp://")) {
            Toast.makeText(this, "A usable FTP address is not available yet.", Toast.LENGTH_SHORT).show()
            return
        }
        val bitmap = try {
            val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
            val matrix = MultiFormatWriter().encode(address, BarcodeFormat.QR_CODE, 720, 720, hints)
            val pixels = IntArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
            android.graphics.Bitmap.createBitmap(matrix.width, matrix.height, android.graphics.Bitmap.Config.ARGB_8888)
                .apply { setPixels(pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height) }
        } catch (_: Exception) {
            Toast.makeText(this, "Could not create the QR code.", Toast.LENGTH_SHORT).show()
            return
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(12), dp(24), dp(8))
        }
        val image = ImageView(this).apply {
            setImageBitmap(bitmap)
            contentDescription = "QR code for $address"
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(dp(240), dp(240))
        }
        val addressView = TextView(this).apply {
            text = address
            textSize = 14f
            gravity = android.view.Gravity.CENTER
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, dp(8))
        }
        val copyButton = Button(this).apply {
            text = "Copy address"
            setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("FTP address", address))
                Toast.makeText(this@MainActivity, "FTP address copied.", Toast.LENGTH_SHORT).show()
            }
        }
        content.addView(image)
        content.addView(addressView)
        content.addView(copyButton)
        AlertDialog.Builder(this).setTitle("Connect with QR code").setView(content).setPositiveButton("Done", null).show()
    }

    private fun loadSettingsIntoViews() {
        val draft = settingsStore.loadSettingsDraft()
        portInput.setText(draft.port)
        passivePortsInput.setText(draft.passivePorts)
        usernameInput.setText(draft.username)
        passwordInput.setText(draft.password)
        anonymousAccessCheckbox.isChecked = draft.anonymousEnabled
    }

    private fun saveSettings(showConfirmation: Boolean): Boolean {
        val settings = FtpSettings(
            port = portInput.text.toString().toIntOrNull() ?: -1,
            passivePorts = passivePortsInput.text.toString().trim(),
            username = usernameInput.text.toString(),
            password = passwordInput.text.toString(),
            anonymousEnabled = anonymousAccessCheckbox.isChecked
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
        if (settingsStore.loadFolders().isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Add a folder to share")
                .setMessage("Select at least one device or folder before starting the FTP server.")
                .setNegativeButton("Later", null)
                .setPositiveButton("Add folder") { _, _ -> beginAddingFolder() }
                .show()
            return
        }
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
        val dotSize = dp(if (running) 12 else 9)
        serverStatusDot.layoutParams = serverStatusDot.layoutParams.apply {
            width = dotSize
            height = dotSize
        }
        serverStatusDot.backgroundTintList = android.content.res.ColorStateList.valueOf(
            ContextCompat.getColor(this, if (running) R.color.status_running else R.color.status_stopped)
        )
        startStopButton.text = if (running || pending) "Stop FTP server" else "Start FTP server"
        val editable = !running && !pending
        portInput.isEnabled = editable
        passivePortsInput.isEnabled = editable
        usernameInput.isEnabled = editable
        passwordInput.isEnabled = editable
        passwordVisibilityButton.isEnabled = editable
        anonymousAccessCheckbox.isEnabled = editable
        saveSettingsButton.isEnabled = editable
        addFolderButton.isEnabled = editable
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
                .filter { it.isUp }
                .flatMap { network ->
                    network.inetAddresses.toList()
                        .filter { !it.isAnyLocalAddress && !it.isMulticastAddress }
                        .map { address -> NetworkAddressCandidate(network.name, address) }
                }
                .distinctBy { it.interfaceName to it.address }
        } catch (error: Exception) {
            ipAddressesText.text = "Unable to enumerate network addresses: ${error.message ?: "unknown error"}"
            allAddressesText.text = ipAddressesText.text
            showAllAddressesButton.isEnabled = false
            return
        }
        val port = portInput.text?.toString()?.takeIf(String::isNotBlank) ?: "2121"
        val primary = PrimaryNetworkAddressSelector.select(addresses)
        ipAddressesText.text = if (primary == null) {
            "No usable IPv4 address found. Connect to Wi-Fi or enable the phone hotspot."
        } else {
            "ftp://${formatAddressForUrl(primary.address)}:$port"
        }
        allAddressesText.text = addresses
            .sortedWith(
                compareBy<NetworkAddressCandidate> { it.interfaceName.lowercase(Locale.ROOT) }
                    .thenBy { it.address.hostAddress.orEmpty() }
            )
            .joinToString("\n") { candidate ->
                "ftp://${formatAddressForUrl(candidate.address)}:$port  (${candidate.interfaceName})"
            }
        showAllAddressesButton.isEnabled = addresses.isNotEmpty()
    }

    private fun formatAddressForUrl(address: java.net.InetAddress): String {
        val host = address.hostAddress.orEmpty()
        return if (address is Inet6Address) "[${host.replace("%", "%25")}]" else host
    }

    private fun toggleAllAddresses() {
        allAddressesText.visibility = if (allAddressesText.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        showAllAddressesButton.text = if (allAddressesText.visibility == View.VISIBLE) {
            "Hide all addresses"
        } else {
            "Show all addresses"
        }
    }

    private fun applySystemBarInsets() {
        val content = findViewById<View>(R.id.mainScrollView)
        val initialLeft = content.paddingLeft
        val initialTop = content.paddingTop
        val initialRight = content.paddingRight
        val initialBottom = content.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                initialLeft + systemBars.left,
                initialTop + systemBars.top,
                initialRight + systemBars.right,
                initialBottom + systemBars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(content)
    }

    private fun togglePasswordVisibility() {
        passwordVisible = !passwordVisible
        passwordInput.transformationMethod = if (passwordVisible) {
            HideReturnsTransformationMethod.getInstance()
        } else {
            PasswordTransformationMethod.getInstance()
        }
        passwordInput.setSelection(passwordInput.text.length)
        passwordVisibilityButton.setImageResource(
            if (passwordVisible) R.drawable.ic_visibility else R.drawable.ic_visibility_off
        )
        passwordVisibilityButton.contentDescription = getString(
            if (passwordVisible) R.string.hide_password else R.string.show_password
        )
    }

    private fun beginAddingFolder() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, "The in-app storage browser requires Android 11 or newer.", Toast.LENGTH_LONG).show()
            return
        }
        if (Environment.isExternalStorageManager()) {
            showStorageBrowser()
            return
        }
        showAllFilesAccessPrompt(openBrowserAfterGrant = true)
    }

    private fun checkAllFilesAccessOnLaunch() {
        if (storageAccessPromptShown) return
        storageAccessPromptShown = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            showAllFilesAccessPrompt(openBrowserAfterGrant = false)
        }
    }

    private fun showAllFilesAccessPrompt(openBrowserAfterGrant: Boolean) {
        AlertDialog.Builder(this)
            .setTitle("Allow access to all shared storage?")
            .setMessage(
                "Multi Folder FTP uses its in-app file browser to browse shared internal storage, SD cards, and USB storage. " +
                    "The FTP login can access only folders you explicitly share. Android still blocks protected app-data folders."
            )
            .setPositiveButton("Open access settings") { _, _ ->
                waitingForAllFilesAccess = true
                checkStorageAccessOnResume = openBrowserAfterGrant
                openAllFilesAccessSettings()
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    private fun openAllFilesAccessSettings() {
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
                checkStorageAccessOnResume = false
                Toast.makeText(this, "Android storage access settings are unavailable on this device.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshStorageAccessStatus() {
        if (!::storageAccessText.isInitialized) return
        storageAccessText.text = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R ->
                "In-app storage browsing requires Android 11 or newer."
            Environment.isExternalStorageManager() ->
                "All-files access is enabled. Browse and share folders below."
            else ->
                "Allow access to manage all files to browse storage."
        }
    }

    private fun showStorageBrowser() {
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

        storageBrowserDialog?.dismiss()
        var selectedRoot: StorageRoot? = null
        var currentDirectory: File? = null
        val entries = mutableListOf<StorageBrowserEntry>()
        val browser = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }
        val pathText = TextView(this).apply {
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
        }
        val navigation = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val listView = ListView(this)
        val volumesButton = Button(this).apply {
            text = "Storage"
            textSize = 12f
            minHeight = dp(36)
            setPadding(dp(6), 0, dp(6), 0)
        }
        val upButton = Button(this).apply {
            text = "Up one folder"
            textSize = 12f
            minHeight = dp(36)
            setPadding(dp(6), 0, dp(6), 0)
            isEnabled = false
        }
        val shareButton = Button(this).apply {
            text = "Share this folder"
            textSize = 12f
            minHeight = dp(36)
            setPadding(dp(6), 0, dp(6), 0)
            isEnabled = false
            setOnClickListener {
                val directory = currentDirectory ?: return@setOnClickListener
                addFileSystemFolder(directory)
            }
        }
        volumesButton.setOnClickListener {
            selectedRoot = null
            currentDirectory = null
            updateStorageBrowser(roots, selectedRoot, currentDirectory, entries, pathText, listView)
            upButton.isEnabled = false
            shareButton.isEnabled = false
        }
        upButton.setOnClickListener {
            val root = selectedRoot ?: return@setOnClickListener
            val current = currentDirectory ?: return@setOnClickListener
            try {
                if (current.canonicalFile != root.directory.canonicalFile) {
                    currentDirectory = current.canonicalFile.parentFile
                    updateStorageBrowser(roots, selectedRoot, currentDirectory, entries, pathText, listView)
                    upButton.isEnabled = currentDirectory != root.directory
                    shareButton.isEnabled = true
                }
            } catch (error: Exception) {
                Toast.makeText(this, "Could not open the parent folder: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
            }
        }
        navigation.addView(volumesButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        navigation.addView(upButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        browser.addView(pathText)
        browser.addView(navigation)
        browser.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        browser.addView(shareButton)

        listView.setOnItemClickListener { _, _, which, _ ->
            val entry = entries.getOrNull(which) ?: return@setOnItemClickListener
            when {
                entry.root != null -> {
                    selectedRoot = entry.root
                    currentDirectory = entry.root.directory
                }
                entry.directory != null -> currentDirectory = entry.directory
                entry.message != null -> Toast.makeText(this, entry.message, Toast.LENGTH_LONG).show()
            }
            updateStorageBrowser(roots, selectedRoot, currentDirectory, entries, pathText, listView)
            upButton.isEnabled = selectedRoot?.let { currentDirectory != it.directory } ?: false
            shareButton.isEnabled = selectedRoot != null && currentDirectory != null
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Browse shared storage")
            .setView(browser)
            .setNegativeButton("Close", null)
            .create()
        storageBrowserDialog = dialog
        dialog.setOnDismissListener {
            if (storageBrowserDialog === dialog) storageBrowserDialog = null
        }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94f).toInt(),
            (resources.displayMetrics.heightPixels * 0.78f).toInt()
        )
        updateStorageBrowser(roots, selectedRoot, currentDirectory, entries, pathText, listView)
    }

    private fun updateStorageBrowser(
        roots: List<StorageRoot>,
        selectedRoot: StorageRoot?,
        currentDirectory: File?,
        entries: MutableList<StorageBrowserEntry>,
        pathText: TextView,
        listView: ListView?
    ) {
        entries.clear()
        if (selectedRoot == null || currentDirectory == null) {
            pathText.text = "Choose a mounted storage volume"
            entries.addAll(roots.map { root ->
                StorageBrowserEntry("${root.label}\n${root.directory.path}", root = root)
            })
        } else {
            try {
                val rootDirectory = selectedRoot.directory.canonicalFile
                val current = currentDirectory.canonicalFile
                if (!current.toPath().startsWith(rootDirectory.toPath())) {
                    Toast.makeText(this, "That folder is outside the selected storage volume.", Toast.LENGTH_LONG).show()
                    pathText.text = "Folder outside selected storage"
                    entries.add(StorageBrowserEntry("This folder cannot be opened", message = "The selected path is outside this storage volume."))
                } else {
                    pathText.text = current.path
                    if (current != rootDirectory) {
                        entries.add(StorageBrowserEntry("[..]  ${current.parentFile?.name ?: "Parent folder"}", directory = current.parentFile))
                    }
                    val children = current.listFiles()
                    if (children == null) {
                        entries.add(StorageBrowserEntry("This folder cannot be listed", message = "Android could not list this folder."))
                    } else {
                        val folders = children.asSequence()
                            .filter { it.isDirectory && it.canRead() }
                            .mapNotNull { child ->
                                try {
                                    val canonicalChild = child.canonicalFile
                                    if (canonicalChild.toPath().startsWith(rootDirectory.toPath())) {
                                        StorageBrowserEntry("[Folder]  ${child.name}", directory = canonicalChild)
                                    } else {
                                        null
                                    }
                                } catch (_: java.io.IOException) {
                                    null
                                }
                            }
                            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
                            .toList()
                        if (folders.isEmpty()) {
                            entries.add(StorageBrowserEntry("No accessible subfolders", message = "There are no accessible subfolders here."))
                        } else {
                            entries.addAll(folders)
                        }
                    }
                }
            } catch (error: Exception) {
                pathText.text = currentDirectory.path
                entries.add(StorageBrowserEntry("Unable to browse this folder", message = error.message ?: "Could not read this folder."))
            }
        }
        listView?.adapter = android.widget.ArrayAdapter(
            this,
            android.R.layout.simple_list_item_1,
            entries.map { it.label }
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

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
                    storageBrowserDialog?.dismiss()
                    true
                }
            }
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
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_card)
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            val heading = TextView(this).apply {
                text = "/${folder.name}"
                textSize = 15f
                setTextColor(ContextCompat.getColor(this@MainActivity, if (isDarkTheme) R.color.dark_text_primary else R.color.light_text_primary))
            }
            val source = TextView(this).apply {
                text = folder.displayLocation
                textSize = 11f
                setTextColor(ContextCompat.getColor(this@MainActivity, if (isDarkTheme) R.color.dark_text_secondary else R.color.light_text_secondary))
            }
            val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val readOnly = CheckBox(this).apply {
                text = "Read only"
                textSize = 12f
                minHeight = dp(34)
                isChecked = folder.readOnly
                setOnCheckedChangeListener { _, checked ->
                    replaceFolder(index, folder.copy(readOnly = checked))
                }
            }
            val rename = Button(this).apply {
                text = "Rename"
                textSize = 11f
                minHeight = dp(34)
                setPadding(dp(6), 0, dp(6), 0)
                backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.folder_rename))
                setTextColor(android.graphics.Color.WHITE)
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
                textSize = 11f
                minHeight = dp(34)
                setPadding(dp(6), 0, dp(6), 0)
                backgroundTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this@MainActivity, R.color.folder_remove))
                setTextColor(android.graphics.Color.WHITE)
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
        } else {
            checkAllFilesAccessOnLaunch()
        }
    }

    @Deprecated("Deprecated in Android")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) checkAllFilesAccessOnLaunch()
    }

    companion object {
        private const val REQUEST_NOTIFICATIONS = 51
        private const val KEY_THEME_TRANSITION_PENDING = "theme_transition_pending"
        private const val THEME_FADE_OUT_MILLIS = 140L
        private const val THEME_FADE_IN_MILLIS = 220L
        private const val SETTINGS_TRANSITION_MILLIS = 220L
    }

    private data class StorageRoot(val label: String, val directory: File)
    private data class StorageBrowserEntry(
        val label: String,
        val root: StorageRoot? = null,
        val directory: File? = null,
        val message: String? = null
    )
}
