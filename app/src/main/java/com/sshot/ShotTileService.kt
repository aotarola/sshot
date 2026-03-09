package com.sshot

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class ShotTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "SShot"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()

        // Collapse the notification shade first
        @Suppress("DEPRECATION")
        collapseStatusBar()

        // Delay to let shade close, then trigger capture
        Handler(Looper.getMainLooper()).postDelayed({
            val intent = Intent("com.sshot.CAPTURE")
            intent.setClassName(packageName, "com.sshot.CaptureReceiver")
            sendBroadcast(intent)
        }, 400)
    }

    @Suppress("DEPRECATION")
    private fun collapseStatusBar() {
        try {
            val statusBarService = getSystemService("statusbar")
            val statusBarManager = Class.forName("android.app.StatusBarManager")
            val collapse = statusBarManager.getMethod("collapsePanels")
            collapse.invoke(statusBarService)
        } catch (_: Exception) {
            // Best-effort collapse
        }
    }
}
