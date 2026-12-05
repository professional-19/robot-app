package com.example.runtime

import android.content.Context
import com.example.data.db.BotDao
import com.example.data.db.BotEntity
import com.example.data.db.ExecutionLogDao
import com.example.data.db.ExecutionLogEntity
import com.example.data.model.BotStatus
import com.example.data.model.ConsoleLine
import com.example.data.model.LiveExecutionState
import com.example.data.storage.BotFileManager
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

class BotProcessManager(
  private val engine: PythonExecutionEngine,
  private val fileManager: BotFileManager,
  private val botDao: BotDao,
  private val logDao: ExecutionLogDao,
  private val dependencyResolver: BotDependencyResolver? = null,
  private val appContext: Context? = null
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val activeJobs = ConcurrentHashMap<String, Job>()
  private val activeExecutionIds = ConcurrentHashMap<String, String>()
  private val stopRequestedBots = ConcurrentHashMap<String, Boolean>()
  private val timeoutTriggeredBots = ConcurrentHashMap<String, Boolean>()

  private val _liveStates = MutableStateFlow<Map<String, LiveExecutionState>>(emptyMap())
  val liveStates: StateFlow<Map<String, LiveExecutionState>> = _liveStates.asStateFlow()

  fun runningBotCount(): Int =
    _liveStates.value.values.count { it.isRunning }

  fun resetStaleRunningStates() {
    scope.launch {
      botDao.resetStaleRunningStatuses()
    }
  }

  fun startBot(bot: BotEntity) {
    if (activeJobs[bot.id]?.isActive == true) return

    val executionId = UUID.randomUUID().toString()
    val startTime = System.currentTimeMillis()
    stopRequestedBots[bot.id] = false
    timeoutTriggeredBots[bot.id] = false
    activeExecutionIds[bot.id] = executionId

    val initialState = LiveExecutionState(
      botId = bot.id,
      executionId = executionId,
      isRunning = true,
      startedAt = startTime,
      statusLabel = "قيد التشغيل",
      consoleLines = listOf(
        ConsoleLine("▶ بدء تنفيذ ${bot.name} (${bot.entryPoint})...", isError = false, timestamp = startTime)
      )
    )
    _liveStates.update { it + (bot.id to initialState) }

    val stdoutBuf = StringBuilder()
    val stderrBuf = StringBuilder()

    val job = scope.launch {
      botDao.updateStatusAndLastRun(bot.id, BotStatus.RUNNING.code, startTime)
      val logId = logDao.insertLog(
        ExecutionLogEntity(
          botId = bot.id,
          startedAt = startTime,
          status = "RUNNING"
        )
      )

      val timeoutJob = launch {
        val limitSeconds = bot.timeoutSeconds.coerceIn(5, 3600)
        delay(limitSeconds * 1000L)
        if (activeExecutionIds[bot.id] == executionId) {
          timeoutTriggeredBots[bot.id] = true
          appendConsoleChunk(bot.id, "\n⏱ تم تجاوز الحد الزمني المسموح (${limitSeconds} ثانية). جارٍ إيقاف العملية...\n", isError = true)
          engine.stopExecution(executionId)
        }
      }

      val callback = object : BotOutputCallback {
        override fun onStdout(text: String) {
          synchronized(stdoutBuf) {
            if (stdoutBuf.length < 250_000) stdoutBuf.append(text)
          }
          appendConsoleChunk(bot.id, text, isError = false)
        }

        override fun onStderr(text: String) {
          synchronized(stderrBuf) {
            if (stderrBuf.length < 250_000) stderrBuf.append(text)
          }
          appendConsoleChunk(bot.id, text, isError = true)
        }
      }

      var exitCode = 1
      try {
        val botDir = File(bot.projectPath)
        if (dependencyResolver != null) {
          appendConsoleChunk(bot.id, "🔍 جارٍ فحص مكتبات الكود والتحقق من النواقص...\n", isError = false)
          val depReport = dependencyResolver.autoInstallMissingDependencies(bot.id, botDir) { msg ->
            appendConsoleChunk(bot.id, "$msg\n", isError = false)
          }
          if (depReport.requiredCount == 0) {
            appendConsoleChunk(bot.id, "✓ لا توجد مكتبات خارجية مطلوبة (المكتبات القياسية تكفي).\n", isError = false)
          }
        }

        val enrichedSettings = buildExecutionSettingsJson(bot.settingsJson)
        exitCode = engine.executeBot(
          executionId = executionId,
          botId = bot.id,
          botDir = botDir,
          entryPoint = bot.entryPoint,
          settingsJson = enrichedSettings,
          extraPackagesDir = fileManager.extraPythonPackagesDir,
          callback = callback
        )
      } catch (t: Throwable) {
        val msg = "\n[Runtime Error] ${t.message ?: t::class.java.simpleName}\n"
        synchronized(stderrBuf) { stderrBuf.append(msg) }
        appendConsoleChunk(bot.id, msg, isError = true)
        exitCode = 1
      } finally {
        timeoutJob.cancel()
      }

      val endTime = System.currentTimeMillis()
      val duration = (endTime - startTime).coerceAtLeast(0L)
      val wasStopped = stopRequestedBots[bot.id] == true
      val wasTimedOut = timeoutTriggeredBots[bot.id] == true

      val finalBotStatus = when {
        wasStopped || wasTimedOut || exitCode == 130 -> BotStatus.STOPPED
        exitCode == 0 -> BotStatus.IDLE
        else -> BotStatus.ERROR
      }
      val finalLogStatus = when {
        wasTimedOut -> "TIMEOUT"
        wasStopped || exitCode == 130 -> "STOPPED"
        exitCode == 0 -> "SUCCESS"
        else -> "ERROR"
      }
      val statusArabic = when (finalLogStatus) {
        "SUCCESS" -> "اكتمل بنجاح (رمز 0)"
        "STOPPED" -> "تم الإيقاف يدوياً"
        "TIMEOUT" -> "انتهت المهلة الزمنية"
        else -> "فشل التنفيذ (رمز $exitCode)"
      }

      appendConsoleChunk(
        bot.id,
        "\n■ انتهت العملية: $statusArabic (${duration} ms)\n",
        isError = finalLogStatus == "ERROR" || finalLogStatus == "TIMEOUT"
      )

      botDao.updateStatus(bot.id, finalBotStatus.code)
      logDao.completeLog(
        logId = logId,
        finishedAt = endTime,
        durationMs = duration,
        status = finalLogStatus,
        exitCode = exitCode,
        outputText = synchronized(stdoutBuf) { stdoutBuf.toString() },
        errorText = synchronized(stderrBuf) { stderrBuf.toString() }
      )

      _liveStates.update { current ->
        val prev = current[bot.id] ?: return@update current
        current + (bot.id to prev.copy(
          isRunning = false,
          finishedAt = endTime,
          exitCode = exitCode,
          statusLabel = statusArabic
        ))
      }

      activeExecutionIds.remove(bot.id)
      activeJobs.remove(bot.id)
    }

    activeJobs[bot.id] = job
  }

  fun stopBot(botId: String) {
    stopRequestedBots[botId] = true
    val execId = activeExecutionIds[botId]
    if (execId != null) {
      scope.launch {
        appendConsoleChunk(botId, "\n⏹ جارٍ إيقاف الروبوت...\n", isError = true)
        engine.stopExecution(execId)
      }
    } else {
      scope.launch {
        botDao.updateStatus(botId, BotStatus.STOPPED.code)
      }
    }
  }

  fun restartBot(bot: BotEntity) {
    scope.launch {
      val currentJob = activeJobs[bot.id]
      if (currentJob != null && currentJob.isActive) {
        stopRequestedBots[bot.id] = true
        activeExecutionIds[bot.id]?.let { engine.stopExecution(it) }
        currentJob.join()
      }
      startBot(bot)
    }
  }

  fun clearConsole(botId: String) {
    _liveStates.update { current ->
      val prev = current[botId] ?: return@update current
      current + (botId to prev.copy(consoleLines = emptyList()))
    }
  }

  private fun appendConsoleChunk(botId: String, chunk: String, isError: Boolean) {
    if (chunk.isEmpty()) return
    val splitLines = chunk.split('\n').filterIndexed { idx, s ->
      idx < chunk.count { it == '\n' } || s.isNotEmpty()
    }
    if (splitLines.isEmpty()) return
    val now = System.currentTimeMillis()
    _liveStates.update { current ->
      val prev = current[botId] ?: return@update current
      val appended = splitLines.map { ConsoleLine(text = it, isError = isError, timestamp = now) }
      val combined = (prev.consoleLines + appended).takeLast(1000)
      current + (botId to prev.copy(consoleLines = combined))
    }
  }

  private fun buildExecutionSettingsJson(baseJson: String): String {
    val obj = runCatching { JSONObject(baseJson) }.getOrElse { JSONObject() }
    if (!obj.has("EXTERNAL_STORAGE_DIR")) {
      obj.put("EXTERNAL_STORAGE_DIR", StoragePermissionHelper.sharedStoragePath())
    }
    if (!obj.has("STORAGE_PERMISSION_GRANTED")) {
      val granted = appContext?.let { StoragePermissionHelper.hasFileAccessPermission(it) } ?: false
      obj.put("STORAGE_PERMISSION_GRANTED", granted.toString())
    }
    return obj.toString()
  }
}
