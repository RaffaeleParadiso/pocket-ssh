package com.example.sshclient.data.model

sealed class AuthMethod {
    data class Password(val password: String) : AuthMethod()
    data class PrivateKey(
        val keyPath: String,
        val passphrase: String? = null
    ) : AuthMethod()
    /**
     * A key that lives entirely inside the app (managed_keys table).
     * The PEM is decrypted in memory only.
     */
    data class ManagedKeyAuth(
        val pem: String,
        val passphrase: String? = null
    ) : AuthMethod()
}

enum class AuthType(val key: String) {
    PASSWORD("password"),
    KEY("key")
}
