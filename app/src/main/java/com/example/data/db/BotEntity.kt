package com.example.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bots")
data class BotEntity(
  @PrimaryKey val id: String,
  val name: String,
  val description: String,
  val language: String = "PYTHON_3_11",
  val iconKey: String = "ROBOT",
  val accentIndex: Int = 0,
  val projectPath: String,
  val entryPoint: String = "main.py",
  val settingsJson: String = "{}",
  val timeoutSeconds: Int = 120,
  val createdAt: Long,
  val lastRunAt: Long? = null,
  val status: String = "IDLE",
  val isImported: Boolean = false,
  val isTrusted: Boolean = true,
  val templateId: String? = null
)
