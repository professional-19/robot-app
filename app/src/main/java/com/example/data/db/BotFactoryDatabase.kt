package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
  entities = [BotEntity::class, ExecutionLogEntity::class],
  version = 1,
  exportSchema = false
)
abstract class BotFactoryDatabase : RoomDatabase() {
  abstract fun botDao(): BotDao
  abstract fun executionLogDao(): ExecutionLogDao

  companion object {
    @Volatile private var INSTANCE: BotFactoryDatabase? = null

    fun getInstance(context: Context): BotFactoryDatabase {
      return INSTANCE ?: synchronized(this) {
        INSTANCE ?: Room.databaseBuilder(
          context.applicationContext,
          BotFactoryDatabase::class.java,
          "bot_factory.db"
        ).build().also { INSTANCE = it }
      }
    }
  }
}
