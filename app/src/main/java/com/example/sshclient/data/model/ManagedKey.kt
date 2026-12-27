package com.example.sshclient.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A user-managed SSH key stored entirely inside the app. The private key
 * material is AES-GCM encrypted via [com.example.sshclient.security.KeystoreHelper]
 * so it never hits disk in plaintext.
 */
@Entity(tableName = "managed_keys")
data class ManagedKey(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val label: String,
    /** "ed25519" / "rsa" — informational. */
    val keyType: String,
    val publicKeyOpenSsh: String,
    val encryptedPrivatePem: String,
    /** Optional passphrase (encrypted) required to decrypt the PEM. Blank = none. */
    val encryptedPassphrase: String = "",
    val comment: String = "",
    val createdAt: Long = System.currentTimeMillis()
)
