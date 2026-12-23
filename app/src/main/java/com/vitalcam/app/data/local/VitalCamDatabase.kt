package com.vitalcam.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PhotoEntryEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class VitalCamDatabase : RoomDatabase() {
    abstract fun photoEntryDao(): PhotoEntryDao

    companion object {
        @Volatile
        private var instance: VitalCamDatabase? = null

        fun getInstance(context: Context): VitalCamDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                VitalCamDatabase::class.java,
                DATABASE_NAME,
            ).addMigrations(MIGRATION_1_2).build().also { instance = it }
        }

        private const val DATABASE_NAME = "vitalcam.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_entries ADD COLUMN insight TEXT")
            }
        }
    }
}