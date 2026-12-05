package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BotDao {
  @Query("SELECT * FROM bots ORDER BY COALESCE(lastRunAt, createdAt) DESC")
  fun observeAllBots(): Flow<List<BotEntity>>

  @Query("SELECT * FROM bots WHERE id = :botId LIMIT 1")
  fun observeBotById(botId: String): Flow<BotEntity?>

  @Query("SELECT * FROM bots WHERE id = :botId LIMIT 1")
  suspend fun getBotById(botId: String): BotEntity?

  @Query("SELECT * FROM bots ORDER BY lastRunAt DESC LIMIT :limit")
  fun observeRecentBots(limit: Int = 5): Flow<List<BotEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertBot(bot: BotEntity)

  @Update
  suspend fun updateBot(bot: BotEntity)

  @Query("UPDATE bots SET status = :status, lastRunAt = :lastRunAt WHERE id = :botId")
  suspend fun updateStatusAndLastRun(botId: String, status: String, lastRunAt: Long)

  @Query("UPDATE bots SET status = :status WHERE id = :botId")
  suspend fun updateStatus(botId: String, status: String)

  @Query("UPDATE bots SET status = 'STOPPED' WHERE status = 'RUNNING'")
  suspend fun resetStaleRunningStatuses()

  @Query("UPDATE bots SET isTrusted = :trusted WHERE id = :botId")
  suspend fun setTrusted(botId: String, trusted: Boolean)

  @Query("DELETE FROM bots WHERE id = :botId")
  suspend fun deleteBotById(botId: String)
}
