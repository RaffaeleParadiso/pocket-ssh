package com.example.sshclient.ssh

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.xfer.FileSystemFile
import net.schmizz.sshj.xfer.TransferListener
import net.schmizz.sshj.common.StreamCopier
import java.io.File

/**
 * Plain entry exposed to UI. Avoids leaking sshj types to ViewModels.
 */
data class SftpEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val isSymlink: Boolean,
    val size: Long,
    val mtime: Long,
    val mode: Int
)

/**
 * Thin, coroutine-friendly wrapper around sshj's SFTPClient.
 *
 * Every remote op is forced onto the IO dispatcher so we can call this
 * directly from UI-level code without risking NetworkOnMainThreadException.
 */
class SftpSession(private val ssh: SSHClient) {
    @Volatile private var sftp: SFTPClient? = null

    private suspend fun client(): SFTPClient = withContext(Dispatchers.IO) {
        sftp ?: ssh.newSFTPClient().also { sftp = it }
    }

    suspend fun list(path: String): List<SftpEntry> = withContext(Dispatchers.IO) {
        val c = client()
        val canonical = canonicalize(path)
        c.ls(canonical).map { info ->
            val attrs: FileAttributes = info.attributes
            val mode = attrs.mode
            val type = mode.type
            val child = joinPath(canonical, info.name)
            SftpEntry(
                name = info.name,
                path = child,
                isDirectory = type == FileMode.Type.DIRECTORY,
                isSymlink = type == FileMode.Type.SYMLINK,
                size = attrs.size,
                mtime = attrs.mtime,
                mode = mode.permissionsMask
            )
        }.sortedWith(
            compareByDescending<SftpEntry> { it.isDirectory }.thenBy { it.name.lowercase() }
        )
    }

    suspend fun canonicalize(path: String): String = withContext(Dispatchers.IO) {
        runCatching { client().canonicalize(path) }.getOrDefault(path)
    }

    suspend fun homeDir(): String = withContext(Dispatchers.IO) {
        runCatching { client().canonicalize(".") }.getOrDefault("/")
    }

    suspend fun stat(path: String): SftpEntry? = withContext(Dispatchers.IO) {
        runCatching {
            val attrs = client().stat(path)
            val name = path.substringAfterLast('/').ifEmpty { path }
            SftpEntry(
                name = name,
                path = path,
                isDirectory = attrs.mode.type == FileMode.Type.DIRECTORY,
                isSymlink = attrs.mode.type == FileMode.Type.SYMLINK,
                size = attrs.size,
                mtime = attrs.mtime,
                mode = attrs.mode.permissionsMask
            )
        }.getOrNull()
    }

    suspend fun mkdir(path: String) = withContext(Dispatchers.IO) { client().mkdir(path) }

    suspend fun delete(path: String, isDir: Boolean) = withContext(Dispatchers.IO) {
        if (isDir) client().rmdir(path) else client().rm(path)
    }

    /** Removes a folder and everything inside it. Symlinks are unlinked, not followed. */
    suspend fun deleteRecursive(path: String) = withContext(Dispatchers.IO) {
        removeTree(client(), path)
    }

    private fun removeTree(c: SFTPClient, path: String) {
        for (info in c.ls(path)) {
            if (info.name == "." || info.name == "..") continue
            if (info.attributes.type == FileMode.Type.DIRECTORY) removeTree(c, info.path)
            else c.rm(info.path)
        }
        c.rmdir(path)
    }

    suspend fun rename(from: String, to: String) = withContext(Dispatchers.IO) {
        client().rename(from, to)
    }

    suspend fun chmod(path: String, mode: Int) = withContext(Dispatchers.IO) {
        client().chmod(path, mode)
    }

    suspend fun download(remotePath: String, localFile: File) = withContext(Dispatchers.IO) {
        val parent = localFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        client().get(remotePath, FileSystemFile(localFile))
    }

    suspend fun downloadWithProgress(
        remotePath: String,
        localFile: File,
        onProgress: (transferred: Long, total: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val parent = localFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val c = client()
        c.fileTransfer.transferListener = progressListener(onProgress)
        try { c.get(remotePath, FileSystemFile(localFile)) }
        finally { c.fileTransfer.transferListener = NoopTransferListener }
    }

    suspend fun upload(localFile: File, remotePath: String) = withContext(Dispatchers.IO) {
        client().put(FileSystemFile(localFile), remotePath)
    }

    suspend fun uploadWithProgress(
        localFile: File,
        remotePath: String,
        onProgress: (transferred: Long, total: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val c = client()
        c.fileTransfer.transferListener = progressListener(onProgress)
        try { c.put(FileSystemFile(localFile), remotePath) }
        finally { c.fileTransfer.transferListener = NoopTransferListener }
    }

    private fun progressListener(
        onProgress: (Long, Long) -> Unit
    ) = object : TransferListener {
        override fun directory(name: String): TransferListener = this
        override fun file(name: String, size: Long): StreamCopier.Listener =
            StreamCopier.Listener { transferred -> onProgress(transferred, size) }
    }

    private object NoopTransferListener : TransferListener {
        override fun directory(name: String): TransferListener = this
        override fun file(name: String, size: Long): StreamCopier.Listener =
            StreamCopier.Listener { }
    }

    fun close() {
        runCatching { sftp?.close() }
        sftp = null
    }

    private fun joinPath(base: String, name: String): String =
        when {
            base.endsWith("/") -> base + name
            else -> "$base/$name"
        }
}
