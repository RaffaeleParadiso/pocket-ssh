package com.example.sshclient.di

import android.content.Context
import androidx.room.Room
import com.example.sshclient.data.local.AppDatabase
import com.example.sshclient.data.local.CommandHistoryDao
import com.example.sshclient.data.local.MIGRATION_1_2
import com.example.sshclient.data.local.MIGRATION_2_3
import com.example.sshclient.data.local.ManagedKeyDao
import com.example.sshclient.data.local.PortForwardDao
import com.example.sshclient.data.local.ProfileDao
import com.example.sshclient.data.local.SnippetDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext ctx: Context): AppDatabase =
        Room.databaseBuilder(ctx, AppDatabase::class.java, "ssh_client.db")
            // No destructive fallback: a schema change without a migration
            // must fail loudly, never silently erase the user's hosts.
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()

    @Provides
    @Singleton
    fun provideProfileDao(db: AppDatabase): ProfileDao = db.profileDao()

    @Provides
    @Singleton
    fun provideSnippetDao(db: AppDatabase): SnippetDao = db.snippetDao()

    @Provides
    @Singleton
    fun provideManagedKeyDao(db: AppDatabase): ManagedKeyDao = db.managedKeyDao()

    @Provides
    @Singleton
    fun providePortForwardDao(db: AppDatabase): PortForwardDao = db.portForwardDao()

    @Provides
    @Singleton
    fun provideCommandHistoryDao(db: AppDatabase): CommandHistoryDao = db.commandHistoryDao()
}
