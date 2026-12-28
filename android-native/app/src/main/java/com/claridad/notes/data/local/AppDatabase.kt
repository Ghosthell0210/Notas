package com.claridad.notes.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.claridad.notes.diag.AppLogger

@Database(entities = [NoteEntity::class], version = 3, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                AppLogger.i("DB", "Running MIGRATION_1_2")
                db.execSQL("ALTER TABLE notes ADD COLUMN reminderAnchorAtMs INTEGER DEFAULT NULL")
                db.execSQL(
                    "UPDATE notes SET reminderAnchorAtMs = reminderDueAtMs WHERE reminderDueAtMs IS NOT NULL"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                AppLogger.i("DB", "Running MIGRATION_2_3")
                db.execSQL("ALTER TABLE notes ADD COLUMN deletedAtMs INTEGER DEFAULT NULL")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                AppLogger.i("DB", "Opening Room database claridad_notes.db v3")
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "claridad_notes.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
