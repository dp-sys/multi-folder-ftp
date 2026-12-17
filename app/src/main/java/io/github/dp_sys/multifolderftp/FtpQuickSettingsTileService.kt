package io.github.dp_sys.multifolderftp

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import androidx.core.content.ContextCompat

class FtpQuickSettingsTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val settings = AppSettingsStore(this)
        if (settings.loadFolders().isEmpty()) {
            Toast.makeText(
                this,
                "Select at least one device or folder in Multi Folder FTP before starting.",
                Toast.LENGTH_LONG
            ).show()
            startActivityAndCollapse(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        val state = settings.loadState()
        if (state == FtpServerService.STATE_RUNNING || state == FtpServerService.STATE_STARTING) {
            startService(Intent(this, FtpServerService::class.java).setAction(FtpServerService.ACTION_STOP))
        } else {
            ContextCompat.startForegroundService(this, Intent(this, FtpServerService::class.java))
        }
        updateTileState()
    }

    private fun updateTileState() {
        val serverState = AppSettingsStore(this).loadState()
        val active = serverState == FtpServerService.STATE_RUNNING || serverState == FtpServerService.STATE_STARTING
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = getString(R.string.tile_label)
            contentDescription = if (active) "Stop FTP server" else "Start FTP server"
            updateTile()
        }
    }
}
