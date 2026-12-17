package io.github.dp_sys.multifolderftp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import java.net.NetworkInterface
import androidx.core.app.NotificationCompat
import org.apache.ftpserver.DataConnectionConfigurationFactory
import org.apache.ftpserver.ConnectionConfigFactory
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.usermanager.PropertiesUserManagerFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import java.io.File
import java.util.concurrent.Executors

class FtpServerService : Service() {
    @Volatile
    private var server: FtpServer? = null
    @Volatile
    private var stopRequested = false
    @Volatile
    private var startRequested = false
    private var wakeLock: PowerManager.WakeLock? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val settingsStore by lazy { AppSettingsStore(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopRequested = true
            executor.execute { stopServer() }
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_NOTIFICATION_DISMISSED) {
            if (server != null || startRequested) {
                val message = if (server == null) {
                    "Starting FTP server"
                } else {
                    val settings = settingsStore.loadSettings()
                    primaryFtpAddress(settings) ?: "FTP server running on port ${settings.port}"
                }
                startForegroundCompat(buildNotification(message))
            } else {
                stopSelf(startId)
            }
            return START_NOT_STICKY
        }

        if (server != null || startRequested) return START_STICKY

        stopRequested = false
        startRequested = true
        setState(STATE_STARTING)
        startForegroundCompat(buildNotification("Starting FTP server"))
        acquireWakeLock()
        executor.execute { startServer() }
        return START_STICKY
    }

    private fun startServer() {
        try {
            val settings = settingsStore.loadSettings()
            settings.validate()?.let { throw IllegalArgumentException(it) }
            val folders = settingsStore.loadFolders()
            if (folders.isEmpty()) throw IllegalStateException("Add at least one shared folder before starting.")

            if (folders.any { it.isFileSystemShare } &&
                (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !Environment.isExternalStorageManager())
            ) {
                throw IllegalStateException("Enable Android's all-files access to share folders browsed from device storage.")
            }
            val unavailableFolder = folders.firstOrNull { folder ->
                folder.filePath?.let { path ->
                    val directory = File(path)
                    !directory.isDirectory || !directory.canRead()
                } == true
            }
            if (unavailableFolder != null) {
                throw IllegalStateException("Shared folder '${unavailableFolder.name}' is unavailable. Check that its storage is mounted.")
            }

            val persistedUris = contentResolver.persistedUriPermissions
                .filter { it.isReadPermission && it.isWritePermission }
                .map { it.uri.toString() }
                .toSet()
            val missingGrant = folders.firstOrNull { !it.isFileSystemShare && it.treeUri !in persistedUris }
            if (missingGrant != null) {
                throw IllegalStateException("Storage access for '${missingGrant.name}' has expired. Remove and add it again.")
            }

            val ftpServer = createServer(settings, folders)
            ftpServer.start()
            if (stopRequested) {
                ftpServer.stop()
                return
            }
            server = ftpServer
            settingsStore.setError(null)
            setState(STATE_RUNNING)
            notificationManager().notify(
                NOTIFICATION_ID,
                buildNotification(primaryFtpAddress(settings) ?: "FTP server running on port ${settings.port}")
            )
        } catch (error: Exception) {
            Log.e(TAG, "FTP server failed to start", error)
            settingsStore.setError(error.message ?: "FTP server could not start.")
            setState(STATE_ERROR)
            startRequested = false
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun createServer(settings: FtpSettings, folders: List<SharedFolder>): FtpServer {
        val userFile = File(cacheDir, "ftp-users.properties")
        if (userFile.exists() && !userFile.delete()) {
            throw IllegalStateException("Could not clear the temporary FTP user database.")
        }
        if (!userFile.createNewFile()) {
            throw IllegalStateException("Could not create the temporary FTP user database.")
        }
        val managerFactory = PropertiesUserManagerFactory().apply {
            setFile(userFile)
            // Match the admin name to the configured account to prevent Apache's default admin/admin user.
            setAdminName(settings.username)
        }
        val userManager = managerFactory.createUserManager()
        val user = BaseUser().apply {
            name = settings.username
            password = settings.password
            homeDirectory = "/"
            authorities = listOf(WritePermission())
        }
        userManager.save(user)

        if (settings.anonymousEnabled) {
            userManager.save(BaseUser().apply {
                name = "anonymous"
                password = ""
                homeDirectory = "/"
                authorities = listOf(WritePermission())
            })
        }

        val dataConfigurationFactory = DataConnectionConfigurationFactory()
        dataConfigurationFactory.setPassivePorts("${settings.passiveStart()}-${settings.passiveEnd()}")
        dataConfigurationFactory.setActiveEnabled(false)
        val dataConfiguration = dataConfigurationFactory.createDataConnectionConfiguration()
        val connectionConfig = ConnectionConfigFactory().apply {
            setAnonymousLoginEnabled(settings.anonymousEnabled)
        }.createConnectionConfig()
        val listener = ListenerFactory().apply {
            setServerAddress("0.0.0.0")
            port = settings.port
            dataConnectionConfiguration = dataConfiguration
        }.createListener()

        return FtpServerFactory().apply {
            setUserManager(userManager)
            setFileSystem(SafFileSystemFactory(this@FtpServerService, folders))
            setConnectionConfig(connectionConfig)
            addListener("default", listener)
        }.createServer()
    }

    private fun stopServer() {
        try {
            server?.stop()
            server = null
        } catch (error: Exception) {
            Log.e(TAG, "FTP server failed to stop cleanly", error)
            settingsStore.setError(error.message ?: "FTP server failed to stop cleanly.")
        } finally {
            releaseWakeLock()
            startRequested = false
            setState(STATE_STOPPED)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:ftp-server").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(message: String): Notification {
        createNotificationChannel()
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FtpServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val address = message.takeIf { it.startsWith("ftp://") }
        val copyIntent = address?.let {
            PendingIntent.getBroadcast(
                this,
                3,
                Intent(this, FtpNotificationActionReceiver::class.java)
                    .setAction(FtpNotificationActionReceiver.ACTION_COPY_ADDRESS)
                    .putExtra(FtpNotificationActionReceiver.EXTRA_ADDRESS, it),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val dismissedIntent = PendingIntent.getForegroundService(
            this,
            4,
            Intent(this, FtpServerService::class.java).setAction(ACTION_NOTIFICATION_DISMISSED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(if (address == null && message == "Starting FTP server") message else address ?: "FTP server running")
            .setContentIntent(openIntent)
            .setDeleteIntent(dismissedIntent)
            .setOngoing(true)
            .apply { if (copyIntent != null) addAction(R.drawable.ic_copy, "Copy address", copyIntent) }
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .build()
            .apply { flags = flags or Notification.FLAG_NO_CLEAR }
    }

    private fun primaryFtpAddress(settings: FtpSettings): String? {
        return try {
            val candidates = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp }
                .flatMap { network ->
                    network.inetAddresses.toList()
                        .filter { !it.isAnyLocalAddress && !it.isMulticastAddress }
                        .map { NetworkAddressCandidate(network.name, it) }
                }
            val address = PrimaryNetworkAddressSelector.select(candidates)?.address ?: return null
            FtpAddressFormatter.format(
                address,
                settings.port.toString(),
                settings.username,
                settings.anonymousEnabled
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FTP server",
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager().createNotificationChannel(channel)
        }
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private fun setState(state: String) {
        settingsStore.setState(state)
        sendBroadcast(Intent(ACTION_STATUS_CHANGED).setPackage(packageName))
        try {
            android.service.quicksettings.TileService.requestListeningState(
                this,
                ComponentName(this, FtpQuickSettingsTileService::class.java)
            )
        } catch (error: Exception) {
            Log.w(TAG, "Could not refresh Quick Settings tile", error)
        }
    }

    override fun onDestroy() {
        try {
            server?.stop()
        } catch (error: Exception) {
            Log.e(TAG, "FTP server shutdown failed", error)
        }
        server = null
        releaseWakeLock()
        executor.shutdownNow()
        if (settingsStore.loadState() != STATE_ERROR) setState(STATE_STOPPED)
        super.onDestroy()
    }

    companion object {
        const val ACTION_STATUS_CHANGED = "io.github.dp_sys.multifolderftp.STATUS_CHANGED"
        const val STATE_STOPPED = "stopped"
        const val STATE_STARTING = "starting"
        const val STATE_RUNNING = "running"
        const val STATE_ERROR = "error"
        const val ACTION_STOP = "io.github.dp_sys.multifolderftp.STOP"
        private const val ACTION_NOTIFICATION_DISMISSED = "io.github.dp_sys.multifolderftp.NOTIFICATION_DISMISSED"
        private const val CHANNEL_ID = "ftp_server"
        private const val NOTIFICATION_ID = 101
        private const val TAG = "FtpServerService"
    }
}
