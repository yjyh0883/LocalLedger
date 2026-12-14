package com.localledger.data.db

import androidx.room.Room
import java.io.File

class DatabaseFactory {
    fun buildFile(dbPath: String): AppDatabase {
        val file = File(dbPath)
        file.parentFile?.mkdirs()
        val builder = Room.databaseBuilder<AppDatabase>(name = file.absolutePath)
        return configureAppDatabase(builder)
    }

    fun buildInMemory(): AppDatabase {
        val builder = Room.inMemoryDatabaseBuilder<AppDatabase>()
        return configureAppDatabase(builder)
    }
}
