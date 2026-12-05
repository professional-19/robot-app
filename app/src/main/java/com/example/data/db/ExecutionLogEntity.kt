package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
  tableName = "execution_logs",
  foreignKeys = [
    ForeignKey(
      entity = BotEntity::class,
      parentColumns = ["id"],
      childColumns = ["botId"],
      onDelete = ForeignKey.CASCADE
    )
  ],
  indices = [Index(value = ["botId"])]
)
data class ExecutionLogEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val botId: String,
  val startedAt: Long,
  val finishedAt: Long? = null,
  val durationMs: Long = 0L,
  val status: String,
  val exitCode: Int = 0,
  val outputText: String = "",
  val errorText: String = ""
)
