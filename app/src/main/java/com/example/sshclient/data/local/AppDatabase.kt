package com.example.sshclient.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.sshclient.data.model.CommandHistory
import com.example.sshclient.data.model.CommandSnippet
import com.example.sshclient.data.model.ManagedKey
import com.example.sshclient.data.model.PortForward
import com.example.sshclient.data.model.SshProfile

@Database(
    entities = [
        SshProfile::class,
        CommandSnippet::class,
        ManagedKey::class,
        PortForward::class,
        CommandHistory::class
    ],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun snippetDao(): SnippetDao
    abstract fun managedKeyDao(): ManagedKeyDao
    abstract fun portForwardDao(): PortForwardDao
    abstract fun commandHistoryDao(): CommandHistoryDao
}

/**
 * v1 → v2: profiles get six new optional columns; three new tables appear
 * (managed_keys, port_forwards, command_history).
 */
val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE profiles ADD COLUMN keepAliveSec INTEGER NOT NULL DEFAULT 30")
        db.execSQL("ALTER TABLE profiles ADD COLUMN jumpHostId INTEGER")
        db.execSQL("ALTER TABLE profiles ADD COLUMN startingDir TEXT")
        db.execSQL("ALTER TABLE profiles ADD COLUMN autoRunCommands TEXT")
        db.execSQL("ALTER TABLE profiles ADD COLUMN envVars TEXT")
        db.execSQL("ALTER TABLE profiles ADD COLUMN managedKeyId INTEGER")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS managed_keys (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                label TEXT NOT NULL,
                keyType TEXT NOT NULL,
                publicKeyOpenSsh TEXT NOT NULL,
                encryptedPrivatePem TEXT NOT NULL,
                encryptedPassphrase TEXT NOT NULL DEFAULT '',
                comment TEXT NOT NULL DEFAULT '',
                createdAt INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS port_forwards (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                profileId INTEGER NOT NULL,
                kind TEXT NOT NULL,
                label TEXT NOT NULL DEFAULT '',
                listenHost TEXT NOT NULL DEFAULT '127.0.0.1',
                listenPort INTEGER NOT NULL,
                targetHost TEXT NOT NULL DEFAULT '127.0.0.1',
                targetPort INTEGER NOT NULL DEFAULT 0,
                autoStart INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS command_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                profileId INTEGER NOT NULL,
                command TEXT NOT NULL,
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}

/** v2 → v3: profiles get lastSftpPath column for per-profile SFTP navigation memory. */
val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE profiles ADD COLUMN lastSftpPath TEXT")
    }
}
