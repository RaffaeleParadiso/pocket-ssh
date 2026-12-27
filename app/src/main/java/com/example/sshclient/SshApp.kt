package com.example.sshclient

import android.app.Application
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.io.PrintWriter
import java.security.Security
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@HiltAndroidApp
class SshApp : Application() {

    @javax.inject.Inject lateinit var agentMonitor: com.example.sshclient.ssh.agents.AgentMonitor

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        agentMonitor.start()
        runCatching {
            Security.removeProvider("BC")
            Security.insertProviderAt(BouncyCastleProvider(), 1)
        }
    }

    /**
     * Write any uncaught exception to <filesDir>/crash.log before letting
     * the system handle it. The file is overwritten each time so the user
     * can easily share the most recent crash.
     */
    private fun installCrashHandler() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val file = File(filesDir, "crash.log")
                PrintWriter(file.outputStream()).use { out ->
                    out.println("== crash @ $ts on thread=${thread.name} ==")
                    throwable.printStackTrace(out)
                    out.flush()
                }
                Log.e("SshApp", "Crash written to ${file.absolutePath}", throwable)
            }
            prev?.uncaughtException(thread, throwable)
        }
    }
}
