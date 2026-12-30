package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        OperatorProfileEntity::class,
        MemoryFactEntity::class,
        ActivityLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class UltronDatabase : RoomDatabase() {
    abstract fun ultronDao(): UltronDao

    companion object {
        fun build(context: Context): UltronDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                UltronDatabase::class.java,
                "ultron_encrypted_vault.db"
            ).build()
        }
    }
}
