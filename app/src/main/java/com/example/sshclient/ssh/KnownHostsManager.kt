package com.example.sshclient.ssh

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class KnownHostsManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    val knownHostsFile: File = File(context.filesDir, "known_hosts").also {
        if (!it.exists()) it.createNewFile()
    }

    /**
     * Remove every entry for [host]:[port], so the next connection
     * attempt re-prompts the user. Safe on a missing file.
     */
    fun forget(host: String, port: Int) {
        if (!knownHostsFile.exists()) return
        val target = if (port == 22) host.lowercase() else "[${host.lowercase()}]:$port"
        val lines = knownHostsFile.readLines().filterNot { raw ->
            val line = raw.trim()
            if (line.isBlank() || line.startsWith("#")) return@filterNot false
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 3) return@filterNot false
            parts[0].split(",").any { it.lowercase() == target }
        }
        knownHostsFile.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}
