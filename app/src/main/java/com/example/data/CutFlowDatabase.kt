package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ProjectEntity::class, FolderEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CutFlowDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao

    companion object {
        @Volatile
        private var INSTANCE: CutFlowDatabase? = null

        fun getInstance(context: Context): CutFlowDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CutFlowDatabase::class.java,
                    "cutflow_studio.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
