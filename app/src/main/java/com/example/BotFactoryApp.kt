package com.example

import android.app.Application
import android.os.Build
import com.example.data.db.BotFactoryDatabase
import com.example.data.repository.BotRepository
import com.example.data.storage.BotFileManager
import com.example.data.storage.ThemePreferences
import com.example.runtime.AndroidNativeRepository
import com.example.runtime.BotDependencyResolver
import com.example.runtime.BotProcessManager
import com.example.runtime.ChaquopyPythonEngine
import com.example.runtime.PipTerminalExecutor
import com.example.runtime.PythonExecutionEngine
import com.example.runtime.PythonPackageManager

class BotFactoryApp : Application() {

  val database: BotFactoryDatabase by lazy { BotFactoryDatabase.getInstance(this) }
  val fileManager: BotFileManager by lazy { BotFileManager(this) }
  val themePreferences: ThemePreferences by lazy { ThemePreferences(this) }
  val pythonEngine: PythonExecutionEngine by lazy { ChaquopyPythonEngine(this) }
  val nativeRepository: AndroidNativeRepository by lazy { AndroidNativeRepository(this) }
  val packageManager: PythonPackageManager by lazy {
    PythonPackageManager(
      engine = pythonEngine,
      fileManager = fileManager,
      runningBotsCountProvider = { processManager.runningBotCount() },
      nativeRepository = nativeRepository
    )
  }
  val dependencyResolver: BotDependencyResolver by lazy {
    BotDependencyResolver(
      packageManager = packageManager,
      fileManager = fileManager
    )
  }
  val processManager: BotProcessManager by lazy {
    BotProcessManager(
      engine = pythonEngine,
      fileManager = fileManager,
      botDao = database.botDao(),
      logDao = database.executionLogDao(),
      dependencyResolver = dependencyResolver,
      appContext = this
    )
  }
  val pipTerminalExecutor: PipTerminalExecutor by lazy {
    PipTerminalExecutor(
      packageManager = packageManager,
      engine = pythonEngine,
      fileManager = fileManager
    )
  }
  val botRepository: BotRepository by lazy {
    BotRepository(
      botDao = database.botDao(),
      logDao = database.executionLogDao(),
      fileManager = fileManager,
      processManager = processManager
    )
  }

  override fun onCreate() {
    super.onCreate()
    if (!Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) {
      pythonEngine.ensureInitialized()
    }
    processManager.resetStaleRunningStates()
  }
}
