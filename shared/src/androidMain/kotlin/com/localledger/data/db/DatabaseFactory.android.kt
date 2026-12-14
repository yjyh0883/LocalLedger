package com.localledger.data.db

import android.content.Context
import androidx.room.Room

/**
 * Android database builder using Room KMP + BundledSQLiteDriver.
 * Optional file-level SQLCipher encryption can be wired here via SupportFactory when needed.
 */
class DatabaseFactory(private val context: Context) {
    fun build(dbName: String = "localledger.db"): AppDatabase {
        val appContext = context.applicationContext
        val dbFile = appContext.getDatabasePath(dbName)
        val builder = Room.databaseBuilder<AppDatabase>(
            context = appContext,
            name = dbFile.absolutePath
        )
        return configureAppDatabase(builder)
    }

    fun buildInMemory(): AppDatabase {
        val builder = Room.inMemoryDatabaseBuilder<AppDatabase>(context.applicationContext)
        return configureAppDatabase(builder)
    }
}
