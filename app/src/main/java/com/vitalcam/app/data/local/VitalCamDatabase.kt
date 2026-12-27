package com.vitalcam.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PhotoEntryEntity::class],
    version = 5,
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
            ).addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
            ).build().also { instance = it }
        }

        private const val DATABASE_NAME = "vitalcam.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_entries ADD COLUMN insight TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_photo_entries_photoUri`")
                db.execSQL("ALTER TABLE `photo_entries` RENAME TO `photo_entries_v2`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `photoUri` TEXT NOT NULL,
                        `pulseRateBpm` REAL,
                        `breathingRateBpm` REAL,
                        `capturedAtMillis` INTEGER NOT NULL,
                        `insight` TEXT
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `photo_entries` (
                        `id`, `photoUri`, `pulseRateBpm`, `breathingRateBpm`, `capturedAtMillis`, `insight`
                    )
                    SELECT `id`, `photoUri`, `pulseRateBpm`, `breathingRateBpm`, `capturedAtMillis`, `insight`
                    FROM `photo_entries_v2`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `photo_entries_v2`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_photo_entries_photoUri` " +
                        "ON `photo_entries` (`photoUri`)",
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `photo_entries` ADD COLUMN `facialExpression` TEXT")
                db.execSQL("ALTER TABLE `photo_entries` ADD COLUMN `facialExpressionConfidence` REAL")
            }
        }

        // The AI insight feature was removed; rebuild the table without the
        // `insight` column. A plain DROP COLUMN is avoided because framework
        // SQLite on older Android versions may predate SQLite 3.35.
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_photo_entries_photoUri`")
                db.execSQL("ALTER TABLE `photo_entries` RENAME TO `photo_entries_v4`")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `photoUri` TEXT NOT NULL,
                        `pulseRateBpm` REAL,
                        `breathingRateBpm` REAL,
                        `capturedAtMillis` INTEGER NOT NULL,
                        `facialExpression` TEXT,
                        `facialExpressionConfidence` REAL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT INTO `photo_entries` (
                        `id`, `photoUri`, `pulseRateBpm`, `breathingRateBpm`,
                        `capturedAtMillis`, `facialExpression`, `facialExpressionConfidence`
                    )
                    SELECT `id`, `photoUri`, `pulseRateBpm`, `breathingRateBpm`,
                        `capturedAtMillis`, `facialExpression`, `facialExpressionConfidence`
                    FROM `photo_entries_v4`
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE `photo_entries_v4`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_photo_entries_photoUri` " +
                        "ON `photo_entries` (`photoUri`)",
                )
            }
        }
    }
}