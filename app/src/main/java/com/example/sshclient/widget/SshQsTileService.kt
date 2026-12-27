package com.example.sshclient.widget

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.sshclient.MainActivity
import com.example.sshclient.ssh.SshSessionManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class SshQsTileService : TileService() {

    @Inject lateinit var sessionManager: SshSessionManager

    override fun onTileAdded()      { refresh() }
    override fun onStartListening() { refresh() }

    private fun refresh() {
        val count = sessionManager.active.value.size
        qsTile?.apply {
            label    = if (count > 0) "$count SSH session${if (count > 1) "s" else ""}" else "SSH Client"
            subtitle = if (count > 0) "active" else "tap to open"
            state    = if (count > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivityAndCollapse(intent)
    }
}
