package com.example.sshclient.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A single SSH port-forwarding rule attached to a profile.
 *
 * [kind] is one of:
 *  * `LOCAL`   — ssh -L: local port on device → remote target from server side.
 *  * `REMOTE`  — ssh -R: remote port on server → local target from device side.
 *  * `DYNAMIC` — ssh -D: device SOCKS proxy tunneled through the server.
 */
@Entity(tableName = "port_forwards")
data class PortForward(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val profileId: Int,
    val kind: String,         // "LOCAL" | "REMOTE" | "DYNAMIC"
    val label: String = "",
    val listenHost: String = "127.0.0.1",
    val listenPort: Int,
    val targetHost: String = "127.0.0.1",
    val targetPort: Int = 0,  // unused for DYNAMIC
    val autoStart: Boolean = false
)
