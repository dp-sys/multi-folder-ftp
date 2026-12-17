package io.github.dp_sys.multifolderftp

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

class FtpNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_COPY_ADDRESS) return
        val address = intent.getStringExtra(EXTRA_ADDRESS)?.takeIf { it.startsWith("ftp://") } ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("FTP address", address))
        Toast.makeText(context, "FTP address copied.", Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val ACTION_COPY_ADDRESS = "io.github.dp_sys.multifolderftp.COPY_ADDRESS"
        const val EXTRA_ADDRESS = "ftp_address"
    }
}
