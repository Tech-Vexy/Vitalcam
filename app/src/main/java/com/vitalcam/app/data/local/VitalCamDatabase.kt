package com.vitalcam.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PhotoEntryEntity::class],
    version = 1,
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
            ).build().also { instance = it }
        }

        private const val DATABASE_NAME = "vitalcam.db"
    }
}