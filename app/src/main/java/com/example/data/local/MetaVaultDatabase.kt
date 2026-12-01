package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [HistoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MetaVaultDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao

    companion object {
        fun create(context: Context): MetaVaultDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                MetaVaultDatabase::class.java,
                "metavault_local.db"
            ).fallbackToDestructiveMigration(dropAllTables = true).build()
    }
}
