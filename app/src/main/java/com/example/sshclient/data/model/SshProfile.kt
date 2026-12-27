package com.example.sshclient.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "profiles")
data class SshProfile(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val label: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    val authType: String = "password",
    val encryptedSecret: String = "",
    val keyPath: String? = null,
    val lastConnected: Long? = null,

    // ── Tier-2 additions ─────────────────────────────────────────────

    /** Number of seconds between SSH keep-alive probes. 0 = disabled. */
    val keepAliveSec: Int = 30,

    /** Optional bastion profile this connection is tunneled through. */
    val jumpHostId: Int? = null,

    /** Remote directory to `cd` into right after auth succeeds. */
    val startingDir: String? = null,

    /** Newline-separated commands to run automatically after connect. */
    val autoRunCommands: String? = null,

    /** Newline-separated KEY=VALUE pairs exported on the remote shell. */
    val envVars: String? = null,

    /** In-app SSH key identifier to use when authType == "key". */
    val managedKeyId: Int? = null,

    /** Last remote directory the user browsed in SFTP, per-profile. */
    val lastSftpPath: String? = null
)
