package com.example.data.repository

import android.net.Uri
import com.example.data.db.BotDao
import com.example.data.db.BotEntity
import com.example.data.db.ExecutionLogDao
import com.example.data.db.ExecutionLogEntity
import com.example.data.model.BotIconKey
import com.example.data.model.BotLanguage
import com.example.data.model.BotStatus
import com.example.data.model.ProjectFileItem
import com.example.data.storage.BotFileManager
import com.example.data.templates.BotTemplateSpec
import com.example.data.templates.BotTemplates
import com.example.runtime.BotProcessManager
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class BotRepository(
  private val botDao: BotDao,
  private val logDao: ExecutionLogDao,
  private val fileManager: BotFileManager,
  private val processManager: BotProcessManager
) {
  val allBots: Flow<List<BotEntity>> = botDao.observeAllBots()
  val recentBots: Flow<List<BotEntity>> = botDao.observeRecentBots(limit = 5)

  fun observeBot(botId: String): Flow<BotEntity?> = botDao.observeBotById(botId)
  fun observeLogs(botId: String): Flow<List<ExecutionLogEntity>> = logDao.observeLogsForBot(botId)

  suspend fun createBot(
    name: String,
    description: String,
    iconKey: BotIconKey,
    accentIndex: Int,
    language: BotLanguage,
    template: BotTemplateSpec
  ): BotEntity = withContext(Dispatchers.IO) {
    val botId = UUID.randomUUID().toString()
    val botDir = fileManager.getBotDir(botId)
    template.files.forEach { (relPath, content) ->
      fileManager.writeBotFile(botDir, relPath, content)
    }
    val entity = BotEntity(
      id = botId,
      name = name.trim(),
      description = description.trim().ifEmpty { template.subtitleArabic },
      language = language.code,
      iconKey = iconKey.key,
      accentIndex = accentIndex,
      projectPath = botDir.absolutePath,
      entryPoint = "main.py",
      settingsJson = template.defaultSettingsJson,
      timeoutSeconds = 120,
      createdAt = System.currentTimeMillis(),
      lastRunAt = null,
      status = BotStatus.IDLE.code,
      isImported = false,
      isTrusted = true,
      templateId = template.id
    )
    botDao.insertBot(entity)
    entity
  }

  suspend fun duplicateBot(source: BotEntity): BotEntity = withContext(Dispatchers.IO) {
    val newId = UUID.randomUUID().toString()
    val newDir = fileManager.getBotDir(newId)
    fileManager.duplicateBotFolder(File(source.projectPath), newDir)
    val copy = source.copy(
      id = newId,
      name = "${source.name} (نسخة)",
      projectPath = newDir.absolutePath,
      createdAt = System.currentTimeMillis(),
      lastRunAt = null,
      status = BotStatus.IDLE.code
    )
    botDao.insertBot(copy)
    copy
  }

  suspend fun renameBot(botId: String, newName: String) = withContext(Dispatchers.IO) {
    val current = botDao.getBotById(botId) ?: return@withContext
    val trimmed = newName.trim()
    if (trimmed.isNotEmpty()) {
      botDao.updateBot(current.copy(name = trimmed))
    }
  }

  suspend fun updateBotSettings(
    botId: String,
    entryPoint: String,
    timeoutSeconds: Int,
    settingsJson: String
  ) = withContext(Dispatchers.IO) {
    val current = botDao.getBotById(botId) ?: return@withContext
    botDao.updateBot(
      current.copy(
        entryPoint = entryPoint.trim().ifEmpty { "main.py" },
        timeoutSeconds = timeoutSeconds.coerceIn(5, 3600),
        settingsJson = settingsJson
      )
    )
  }

  suspend fun trustImportedBot(botId: String) = withContext(Dispatchers.IO) {
    botDao.setTrusted(botId, true)
  }

  suspend fun deleteBot(bot: BotEntity) = withContext(Dispatchers.IO) {
    processManager.stopBot(bot.id)
    fileManager.deleteBotFolder(File(bot.projectPath))
    botDao.deleteBotById(bot.id)
  }

  suspend fun clearBotLogs(botId: String) = withContext(Dispatchers.IO) {
    logDao.clearLogsForBot(botId)
  }

  suspend fun importBotFromZip(uri: Uri): BotEntity = withContext(Dispatchers.IO) {
    val botId = UUID.randomUUID().toString()
    val targetDir = fileManager.getBotDir(botId)
    val manifest = try {
      fileManager.importBotFromUri(uri, targetDir)
    } catch (t: Throwable) {
      fileManager.deleteBotFolder(targetDir)
      throw t
    }
    val fallbackName = (fileManager.queryDisplayName(uri) ?: "Imported Bot")
      .removeSuffix(".zip")
      .ifBlank { "روبوت مستورد" }

    val entity = BotEntity(
      id = botId,
      name = manifest.name ?: fallbackName,
      description = manifest.description ?: "مشروع مستورد من أرشيف ZIP (${manifest.extractedFilesCount} ملف)",
      language = BotLanguage.PYTHON_3_11.code,
      iconKey = manifest.iconKey ?: BotIconKey.ROBOT.key,
      accentIndex = 3,
      projectPath = targetDir.absolutePath,
      entryPoint = manifest.entryPoint ?: "main.py",
      settingsJson = manifest.settingsJson ?: "{}",
      timeoutSeconds = 120,
      createdAt = System.currentTimeMillis(),
      lastRunAt = null,
      status = BotStatus.IDLE.code,
      isImported = true,
      isTrusted = false,
      templateId = null
    )
    botDao.insertBot(entity)
    entity
  }

  suspend fun exportBotToZip(bot: BotEntity, destUri: Uri) = withContext(Dispatchers.IO) {
    fileManager.exportBotToUri(
      botDir = File(bot.projectPath),
      destUri = destUri,
      botName = bot.name,
      botDescription = bot.description,
      entryPoint = bot.entryPoint,
      iconKey = bot.iconKey,
      settingsJson = bot.settingsJson
    )
  }

  suspend fun listFiles(bot: BotEntity): List<ProjectFileItem> = withContext(Dispatchers.IO) {
    fileManager.listProjectFiles(File(bot.projectPath))
  }

  suspend fun readFile(bot: BotEntity, relativePath: String): String = withContext(Dispatchers.IO) {
    fileManager.readBotFile(File(bot.projectPath), relativePath)
  }

  suspend fun writeFile(bot: BotEntity, relativePath: String, content: String) = withContext(Dispatchers.IO) {
    fileManager.writeBotFile(File(bot.projectPath), relativePath, content)
  }

  suspend fun createFile(bot: BotEntity, relativePath: String, initialContent: String = ""): Boolean =
    withContext(Dispatchers.IO) {
      fileManager.createEmptyFile(File(bot.projectPath), relativePath, initialContent)
    }

  suspend fun createDirectory(bot: BotEntity, relativePath: String): Boolean =
    withContext(Dispatchers.IO) {
      fileManager.createDirectory(File(bot.projectPath), relativePath)
    }

  suspend fun deleteFileEntry(bot: BotEntity, relativePath: String): Boolean =
    withContext(Dispatchers.IO) {
      fileManager.deleteBotEntry(File(bot.projectPath), relativePath)
    }

  suspend fun renameFileEntry(bot: BotEntity, oldRel: String, newName: String): String? =
    withContext(Dispatchers.IO) {
      fileManager.renameBotEntry(File(bot.projectPath), oldRel, newName)
    }

  suspend fun importFileIntoBot(bot: BotEntity, uri: Uri): String = withContext(Dispatchers.IO) {
    fileManager.importSingleFileFromUri(File(bot.projectPath), uri)
  }

  suspend fun exportFileFromBot(bot: BotEntity, relativePath: String, destUri: Uri) =
    withContext(Dispatchers.IO) {
      fileManager.exportSingleFileToUri(File(bot.projectPath), relativePath, destUri)
    }

  suspend fun seedWelcomeBotIfFirstLaunch() = withContext(Dispatchers.IO) {
    // Only seeds one helpful sample bot if database is completely empty on first launch?
    // Wait: Let's keep it optional or seed one starter bot so user immediately sees a working example OR let empty state shine.
    // Actually user prompt mentions templates & creating bots; having zero bots or 1 starter?
    // Better: Don't force fake data; let empty state show hero banner + quick template shortcuts!
  }
}
