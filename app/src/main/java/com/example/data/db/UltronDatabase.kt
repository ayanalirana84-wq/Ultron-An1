package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        OperatorProfileEntity::class,
        MemoryFactEntity::class,
        ActivityLogEntity::class,
        ActionTraceEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class UltronDatabase : RoomDatabase() {
    abstract fun ultronDao(): UltronDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `action_traces` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `appPackage` TEXT NOT NULL,
                        `subGoalKey` TEXT NOT NULL,
                        `screenWidth` INTEGER NOT NULL,
                        `screenHeight` INTEGER NOT NULL,
                        `encryptedStepsJson` TEXT NOT NULL,
                        `successCount` INTEGER NOT NULL,
                        `lastUsedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun build(context: Context): UltronDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                UltronDatabase::class.java,
                "ultron_encrypted_vault.db"
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
