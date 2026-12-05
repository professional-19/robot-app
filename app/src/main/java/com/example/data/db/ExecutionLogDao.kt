package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ExecutionLogDao {
  @Query("SELECT * FROM execution_logs WHERE botId = :botId ORDER BY startedAt DESC LIMIT 50")
  fun observeLogsForBot(botId: String): Flow<List<ExecutionLogEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertLog(log: ExecutionLogEntity): Long

  @Query(
    """
    UPDATE execution_logs
    SET finishedAt = :finishedAt, durationMs = :durationMs, status = :status,
        exitCode = :exitCode, outputText = :outputText, errorText = :errorText
    WHERE id = :logId
    """
  )
  suspend fun completeLog(
    logId: Long,
    finishedAt: Long,
    durationMs: Long,
    status: String,
    exitCode: Int,
    outputText: String,
    errorText: String
  )

  @Query("DELETE FROM execution_logs WHERE botId = :botId")
  suspend fun clearLogsForBot(botId: String)
}
