package com.example.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ApiProfileEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        SavedItemEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class VeaxDatabase : RoomDatabase() {
    abstract fun apiProfileDao(): ApiProfileDao
    abstract fun chatDao(): ChatDao

    companion object {
        @Volatile
        private var INSTANCE: VeaxDatabase? = null

        fun getInstance(context: Context): VeaxDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VeaxDatabase::class.java,
                    "veax_ai_database.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
