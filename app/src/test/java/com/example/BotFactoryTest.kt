package com.example

import android.content.Context
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.BotFactoryDatabase
import com.example.data.model.BotDependencyStatus
import com.example.data.model.BotIconKey
import com.example.data.model.BotLanguage
import com.example.data.model.BotStatus
import com.example.data.model.CompatibilityStatus
import com.example.data.model.PackageInstallResult
import com.example.data.model.TerminalLineKind
import com.example.data.repository.BotRepository
import com.example.data.storage.BotFileManager
import com.example.data.templates.BotTemplates
import com.example.runtime.AndroidNativeRepository
import com.example.runtime.BotDependencyResolver
import com.example.runtime.BotOutputCallback
import com.example.runtime.BotProcessManager
import com.example.runtime.PipTerminalExecutor
import com.example.runtime.PythonExecutionEngine
import com.example.runtime.PythonPackageManager
import com.example.runtime.StoragePermissionHelper
import org.robolectric.util.ReflectionHelpers
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BotFactoryTest {

  private lateinit var context: Context
  private lateinit var db: BotFactoryDatabase
  private lateinit var fileManager: BotFileManager
  private lateinit var repository: BotRepository
  private lateinit var processManager: BotProcessManager
  private lateinit var hostPythonEngine: PythonExecutionEngine
  private lateinit var packageManager: PythonPackageManager
  private lateinit var terminalExecutor: PipTerminalExecutor

  private fun runnerScriptFile(): File =
    File("src/main/python/bot_runner.py").let {
      if (it.exists()) it else File("app/src/main/python/bot_runner.py")
    }

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, BotFactoryDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    fileManager = BotFileManager(context)
    fileManager.globalSitePackagesDir.deleteRecursively()
    fileManager.globalSitePackagesDir.mkdirs()
    fileManager.wheelCacheDir.deleteRecursively()
    fileManager.wheelCacheDir.mkdirs()

    val runnerPath = runnerScriptFile().absolutePath
    hostPythonEngine = object : PythonExecutionEngine {
      override fun ensureInitialized() {}
      override fun getPythonVersion(): String = "3.11.2"

      override fun executeBot(
        executionId: String,
        botId: String,
        botDir: File,
        entryPoint: String,
        settingsJson: String,
        extraPackagesDir: File,
        callback: BotOutputCallback
      ): Int {
        val escapedSettings = settingsJson.replace("\\", "\\\\").replace("\"", "\\\"")
        val driver = """
          |import importlib.util, sys
          |spec = importlib.util.spec_from_file_location("bot_runner", r"$runnerPath")
          |mod = importlib.util.module_from_spec(spec)
          |spec.loader.exec_module(mod)
          |class Cb:
          |    def onStdout(self, s): sys.__stdout__.write(s)
          |    def onStderr(self, s): sys.__stderr__.write(s)
          |code = mod.execute_bot(r"$executionId", r"$botId", r"${botDir.absolutePath}", r"$entryPoint", "$escapedSettings", r"${extraPackagesDir.absolutePath}", Cb())
          |sys.exit(code)
        """.trimMargin()
        val proc = ProcessBuilder("python3", "-c", driver).start()
        val out = proc.inputStream.bufferedReader().readText()
        val err = proc.errorStream.bufferedReader().readText()
        val exit = proc.waitFor()
        if (out.isNotEmpty()) callback.onStdout(out)
        if (err.isNotEmpty()) callback.onStderr(err)
        return exit
      }

      override fun executeSnippet(
        code: String,
        extraPackagesDir: File,
        callback: BotOutputCallback
      ): Int {
        val b64 = java.util.Base64.getEncoder().encodeToString(code.toByteArray(Charsets.UTF_8))
        val driver = """
          |import base64, importlib.util, sys
          |spec = importlib.util.spec_from_file_location("bot_runner", r"$runnerPath")
          |mod = importlib.util.module_from_spec(spec)
          |spec.loader.exec_module(mod)
          |class Cb:
          |    def onStdout(self, s): sys.__stdout__.write(s)
          |    def onStderr(self, s): sys.__stderr__.write(s)
          |snippet = base64.b64decode("$b64").decode("utf-8")
          |sys.exit(mod.execute_snippet(snippet, r"${extraPackagesDir.absolutePath}", Cb()))
        """.trimMargin()
        val proc = ProcessBuilder("python3", "-c", driver).start()
        val out = proc.inputStream.bufferedReader().readText()
        val err = proc.errorStream.bufferedReader().readText()
        val exit = proc.waitFor()
        if (out.isNotEmpty()) callback.onStdout(out)
        if (err.isNotEmpty()) callback.onStderr(err)
        return exit
      }

      override fun executeScriptFile(
        scriptFile: File,
        argsJson: String,
        workingDir: File,
        extraPackagesDir: File,
        callback: BotOutputCallback
      ): Int {
        val b64Args = java.util.Base64.getEncoder().encodeToString(argsJson.toByteArray(Charsets.UTF_8))
        val driver = """
          |import base64, importlib.util, sys
          |spec = importlib.util.spec_from_file_location("bot_runner", r"$runnerPath")
          |mod = importlib.util.module_from_spec(spec)
          |spec.loader.exec_module(mod)
          |class Cb:
          |    def onStdout(self, s): sys.__stdout__.write(s)
          |    def onStderr(self, s): sys.__stderr__.write(s)
          |args_s = base64.b64decode("$b64Args").decode("utf-8")
          |sys.exit(mod.execute_script_file(r"${scriptFile.absolutePath}", args_s, r"${workingDir.absolutePath}", r"${extraPackagesDir.absolutePath}", Cb()))
        """.trimMargin()
        val proc = ProcessBuilder("python3", "-c", driver).start()
        val out = proc.inputStream.bufferedReader().readText()
        val err = proc.errorStream.bufferedReader().readText()
        val exit = proc.waitFor()
        if (out.isNotEmpty()) callback.onStdout(out)
        if (err.isNotEmpty()) callback.onStderr(err)
        return exit
      }

      override fun executeModule(
        moduleName: String,
        argsJson: String,
        workingDir: File,
        extraPackagesDir: File,
        callback: BotOutputCallback
      ): Int {
        val b64Args = java.util.Base64.getEncoder().encodeToString(argsJson.toByteArray(Charsets.UTF_8))
        val driver = """
          |import base64, importlib.util, sys
          |spec = importlib.util.spec_from_file_location("bot_runner", r"$runnerPath")
          |mod = importlib.util.module_from_spec(spec)
          |spec.loader.exec_module(mod)
          |class Cb:
          |    def onStdout(self, s): sys.__stdout__.write(s)
          |    def onStderr(self, s): sys.__stderr__.write(s)
          |args_s = base64.b64decode("$b64Args").decode("utf-8")
          |sys.exit(mod.execute_module(r"$moduleName", args_s, r"${workingDir.absolutePath}", r"${extraPackagesDir.absolutePath}", Cb()))
        """.trimMargin()
        val proc = ProcessBuilder("python3", "-c", driver).start()
        val out = proc.inputStream.bufferedReader().readText()
        val err = proc.errorStream.bufferedReader().readText()
        val exit = proc.waitFor()
        if (out.isNotEmpty()) callback.onStdout(out)
        if (err.isNotEmpty()) callback.onStderr(err)
        return exit
      }

      override fun stopExecution(executionId: String): Boolean = true

      override fun listInstalledPackagesJson(extraPackagesDir: File): String {
        val driver = """
          |import importlib.util
          |spec = importlib.util.spec_from_file_location("bot_runner", r"$runnerPath")
          |mod = importlib.util.module_from_spec(spec)
          |spec.loader.exec_module(mod)
          |print(mod.list_installed_packages(r"${extraPackagesDir.absolutePath}"))
        """.trimMargin()
        val proc = ProcessBuilder("python3", "-c", driver).start()
        val out = proc.inputStream.bufferedReader().readText().trim()
        proc.waitFor()
        return out.ifBlank { "[]" }
      }

      override fun checkEnvironmentConflictsJson(extraPackagesDir: File): String = "[]"
      override fun getSysPathsJson(extraPackagesDir: File): String =
        "[\"${extraPackagesDir.absolutePath.replace("\\", "\\\\")}\"]"
    }

    processManager = BotProcessManager(hostPythonEngine, fileManager, db.botDao(), db.executionLogDao())
    val nativeRepo = AndroidNativeRepository(context)
    packageManager = PythonPackageManager(
      engine = hostPythonEngine,
      fileManager = fileManager,
      runningBotsCountProvider = { processManager.runningBotCount() },
      nativeRepository = nativeRepo
    )
    terminalExecutor = PipTerminalExecutor(packageManager, hostPythonEngine, fileManager)
    repository = BotRepository(db.botDao(), db.executionLogDao(), fileManager, processManager)
  }

  @After
  fun tearDown() {
    db.close()
    fileManager.botsRootDir.deleteRecursively()
    fileManager.globalSitePackagesDir.deleteRecursively()
    fileManager.wheelCacheDir.deleteRecursively()
  }

  @Test
  fun createDuplicateRenameAndDeleteBotPersistsCorrectly() = runBlocking {
    val tpl = BotTemplates.findById("data_bot")
    val created = repository.createBot(
      name = "روبوت المبيعات",
      description = "تحليل ملفات CSV",
      iconKey = BotIconKey.DATA,
      accentIndex = 5,
      language = BotLanguage.PYTHON_3_11,
      template = tpl
    )

    val all = repository.allBots.first()
    assertEquals(1, all.size)
    assertTrue(File(created.projectPath, "main.py").exists())
    assertTrue(File(created.projectPath, "sales_data.csv").exists())

    repository.renameBot(created.id, "روبوت الإحصاء")
    val renamed = db.botDao().getBotById(created.id)
    assertEquals("روبوت الإحصاء", renamed?.name)

    val copy = repository.duplicateBot(renamed!!)
    assertEquals(2, repository.allBots.first().size)
    assertTrue(File(copy.projectPath, "main.py").exists())

    repository.deleteBot(created)
    assertFalse(File(created.projectPath).exists())
    assertEquals(1, repository.allBots.first().size)
  }

  @Test
  fun exportAndImportZipPreservesFilesAndProtectsAgainstZipSlip() = runBlocking {
    val tpl = BotTemplates.findById("file_bot")
    val bot = repository.createBot(
      name = "File Export Bot",
      description = "Zip roundtrip",
      iconKey = BotIconKey.FILE,
      accentIndex = 1,
      language = BotLanguage.PYTHON_3_11,
      template = tpl
    )
    repository.writeFile(bot, "custom/helper.py", "def greet(): return 'hi'\n")

    val baos = ByteArrayOutputStream()
    fileManager.exportBotToZip(
      botDir = File(bot.projectPath),
      outputStream = baos,
      botName = bot.name,
      botDescription = bot.description,
      entryPoint = bot.entryPoint,
      iconKey = bot.iconKey,
      settingsJson = bot.settingsJson
    )

    val importDir = fileManager.getBotDir("imported_test_bot")
    val manifest = fileManager.importBotFromZip(ByteArrayInputStream(baos.toByteArray()), importDir)
    assertEquals("File Export Bot", manifest.name)
    assertTrue(File(importDir, "main.py").exists())
    assertTrue(File(importDir, "custom/helper.py").exists())

    // Zip Slip rejection test
    val maliciousZip = ByteArrayOutputStream()
    ZipOutputStream(maliciousZip).use { zos ->
      zos.putNextEntry(ZipEntry("../../evil.py"))
      zos.write("print('pwn')".toByteArray())
      zos.closeEntry()
    }
    var threwSecurity = false
    try {
      fileManager.importBotFromZip(
        ByteArrayInputStream(maliciousZip.toByteArray()),
        fileManager.getBotDir("malicious_test")
      )
    } catch (_: SecurityException) {
      threwSecurity = true
    }
    assertTrue(threwSecurity)
  }

  @Test
  fun endToEndGlobalPackageManagerAndTerminalWorkflow() = runBlocking {
    // 1. Install requests from GlobalPackageManager UI API
    val reqResult = packageManager.installPackage("requests")
    assertTrue("Expected requests install success, got $reqResult", reqResult is PackageInstallResult.Success)

    // 2. Install beautifulsoup4 via Terminal
    val termLines = mutableListOf<String>()
    terminalExecutor.executeCommand("pip install beautifulsoup4") { line ->
      termLines.add(line.text)
    }
    assertTrue(
      "Expected beautifulsoup4 installed via Terminal: $termLines",
      termLines.any { it.contains("Successfully installed beautifulsoup4", ignoreCase = true) }
    )

    // Verify pip list & pip show & pip freeze
    val listLines = mutableListOf<String>()
    terminalExecutor.executeCommand("pip list") { listLines.add(it.text) }
    assertTrue(listLines.any { it.contains("requests") })
    assertTrue(listLines.any { it.contains("beautifulsoup4") })

    val showLines = mutableListOf<String>()
    terminalExecutor.executeCommand("pip show requests") { showLines.add(it.text) }
    assertTrue(showLines.any { it.startsWith("Name: requests") })

    // 3. Import both libraries from TWO different bots using shared global_site_packages
    val bot1 = repository.createBot(
      "Bot Alpha", "Imports requests and bs4", BotIconKey.ROBOT, 0, BotLanguage.PYTHON_3_11, BotTemplates.emptyProject
    )
    repository.writeFile(
      bot1,
      "main.py",
      "import requests\nimport bs4\nprint('BOT1_OK', requests.__name__, bs4.__name__)\n"
    )

    val bot2 = repository.createBot(
      "Bot Beta", "Also imports requests and bs4", BotIconKey.WEB, 1, BotLanguage.PYTHON_3_11, BotTemplates.emptyProject
    )
    repository.writeFile(
      bot2,
      "main.py",
      "import requests, bs4\nfrom bs4 import BeautifulSoup\nsoup = BeautifulSoup('<h1>Hi</h1>', 'html.parser')\nprint('BOT2_OK', soup.h1.text)\n"
    )

    val out1 = StringBuilder()
    val exit1 = hostPythonEngine.executeBot(
      "e1", bot1.id, File(bot1.projectPath), "main.py", "{}", fileManager.globalSitePackagesDir,
      object : BotOutputCallback {
        override fun onStdout(text: String) { out1.append(text) }
        override fun onStderr(text: String) { out1.append(text) }
      }
    )
    assertEquals("Bot 1 failed: $out1", 0, exit1)
    assertTrue("Bot 1 output: $out1", out1.toString().contains("BOT1_OK requests bs4"))

    val out2 = StringBuilder()
    val exit2 = hostPythonEngine.executeBot(
      "e2", bot2.id, File(bot2.projectPath), "main.py", "{}", fileManager.globalSitePackagesDir,
      object : BotOutputCallback {
        override fun onStdout(text: String) { out2.append(text) }
        override fun onStderr(text: String) { out2.append(text) }
      }
    )
    assertEquals("Bot 2 failed: $out2", 0, exit2)
    assertTrue("Bot 2 output: $out2", out2.toString().contains("BOT2_OK Hi"))

    // 4. Uninstall beautifulsoup4 and verify import fails afterwards
    val (uninstalled, uninstallMsg) = packageManager.uninstallPackage("beautifulsoup4")
    assertTrue("Uninstall failed: $uninstallMsg", uninstalled)

    val outAfterUninstall = StringBuilder()
    val exitAfterUninstall = hostPythonEngine.executeSnippet(
      "import bs4",
      fileManager.globalSitePackagesDir,
      object : BotOutputCallback {
        override fun onStdout(text: String) { outAfterUninstall.append(text) }
        override fun onStderr(text: String) { outAfterUninstall.append(text) }
      }
    )
    assertTrue("Expected non-zero exit after uninstalling bs4", exitAfterUninstall != 0)
    assertTrue(
      "Expected ModuleNotFoundError, got: $outAfterUninstall",
      outAfterUninstall.toString().contains("ModuleNotFoundError") || outAfterUninstall.toString().contains("No module named")
    )

    // 5. Update a package (install older tabulate==0.8.10, detect update, upgrade to latest)
    val oldInstall = packageManager.installPackage("tabulate==0.8.10")
    assertTrue("Expected tabulate==0.8.10 success, got $oldInstall", oldInstall is PackageInstallResult.Success)
    val updates = packageManager.checkForUpdates()
    assertTrue("Expected update available for tabulate, found: $updates", updates.containsKey("tabulate"))
    val updated = packageManager.updatePackage("tabulate")
    assertTrue("Expected update success, got $updated", updated is PackageInstallResult.Success)
    val updatedPkg = packageManager.getPackageDetails("tabulate")
    assertNotNull(updatedPkg)
    assertFalse("Expected version newer than 0.8.10", updatedPkg?.version == "0.8.10")

    // 6. Install from requirements.txt
    val reqResults = packageManager.installRequirementsTxt("colorama\ntabulate\n")
    assertTrue(reqResults.all { it is PackageInstallResult.Success })
    assertNotNull(packageManager.getPackageDetails("colorama"))

    // 7. Attempt package requiring external NDK cp311 build (scipy) and verify safe block + explanation
    val scipyRes = packageManager.installPackage("scipy")
    assertTrue("Expected AndroidLimitation for scipy, got $scipyRes", scipyRes is PackageInstallResult.AndroidLimitation)
    val blocked = packageManager.getBlockedAttempts()
    assertTrue(blocked.any { it.first.equals("scipy", ignoreCase = true) })
  }

  @Test
  fun androidNativePackageRepositoryWorkflow() = runBlocking {
    val prevAbis = Build.SUPPORTED_ABIS
    try {
      ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a", "armeabi-v7a"))
      val nativeRepo = AndroidNativeRepository(context)

      // 1. Catalog verification
      val catalog = packageManager.getNativeRepoCatalog()
      assertTrue(catalog.any { it.name.equals("numpy", ignoreCase = true) && it.isAvailableForDevice && !it.requiresNdkBuild })
      assertTrue(catalog.any { it.name.equals("Pillow", ignoreCase = true) && it.isAvailableForDevice && !it.requiresNdkBuild })
      assertTrue(catalog.any { it.name.equals("pandas", ignoreCase = true) && it.isAvailableForDevice && !it.requiresNdkBuild })
      assertTrue(catalog.any { it.name.equals("matplotlib", ignoreCase = true) && it.isAvailableForDevice && !it.requiresNdkBuild })
      assertTrue(catalog.any { it.name.equals("lxml", ignoreCase = true) && it.isAvailableForDevice && !it.requiresNdkBuild })
      assertTrue(catalog.any { it.name.equals("opencv-python", ignoreCase = true) && it.requiresNdkBuild })
      assertTrue(catalog.any { it.name.equals("scipy", ignoreCase = true) && it.requiresNdkBuild })
      assertTrue(catalog.any { it.name.equals("scikit-learn", ignoreCase = true) && it.requiresNdkBuild })

      // 2. Install NumPy (plus OpenBLAS/gfortran/libc++ deps) with SHA-256 + ELF AArch64 validation
      val npRes = packageManager.installPackage("numpy")
      assertTrue("Expected NumPy install success, got $npRes", npRes is PackageInstallResult.Success)
      val npSo = File(fileManager.globalSitePackagesDir, "numpy/core/_multiarray_umath.so")
      assertTrue("Expected numpy _multiarray_umath.so extracted", npSo.exists())
      assertTrue("Expected valid ARM64 ELF header", nativeRepo.verifyElfMatchesAbi(npSo, "arm64-v8a"))
      assertTrue(File(fileManager.globalSitePackagesDir, "chaquopy/lib/libopenblas.so").exists())

      // 3. Install Pillow via Terminal
      val pilTermLines = mutableListOf<String>()
      terminalExecutor.executeCommand("pip install pillow") { pilTermLines.add(it.text) }
      assertTrue(
        "Expected Pillow installed via terminal: $pilTermLines",
        pilTermLines.any { it.contains("Successfully installed Pillow", ignoreCase = true) }
      )
      val pilSo = File(fileManager.globalSitePackagesDir, "PIL/_imaging.so")
      assertTrue("Expected PIL/_imaging.so extracted", pilSo.exists())
      assertTrue("Expected valid ARM64 ELF header for Pillow", nativeRepo.verifyElfMatchesAbi(pilSo, "arm64-v8a"))

      // 4. Install Pandas + pure-Python deps (python-dateutil, pytz, tzdata, six) + lxml
      val pdRes = packageManager.installPackage("pandas")
      assertTrue("Expected Pandas install success, got $pdRes", pdRes is PackageInstallResult.Success)
      assertTrue(File(fileManager.globalSitePackagesDir, "pandas/_libs/algos.so").exists())
      assertNotNull(packageManager.getPackageDetails("python-dateutil"))

      val lxmlRes = packageManager.installPackage("lxml")
      assertTrue("Expected lxml install success, got $lxmlRes", lxmlRes is PackageInstallResult.Success)
      assertTrue(File(fileManager.globalSitePackagesDir, "lxml/etree.so").exists())

      // 4b. Install Matplotlib + kiwisolver + contourpy + fonttools + cycler + pyparsing + packaging
      val mplRes = packageManager.installPackage("matplotlib")
      assertTrue("Expected Matplotlib install success, got $mplRes", mplRes is PackageInstallResult.Success)
      val mplSo = File(fileManager.globalSitePackagesDir, "matplotlib/ft2font.so")
      assertTrue("Expected matplotlib/ft2font.so extracted", mplSo.exists())
      assertTrue("Expected valid ARM64 ELF header for Matplotlib", nativeRepo.verifyElfMatchesAbi(mplSo, "arm64-v8a"))
      assertTrue(File(fileManager.globalSitePackagesDir, "matplotlib/mpl-data/matplotlibrc").exists())
      assertFalse("matplotlib tests must stay stripped", File(fileManager.globalSitePackagesDir, "matplotlib/tests").exists())
      assertNotNull(packageManager.getPackageDetails("kiwisolver"))
      assertNotNull(packageManager.getPackageDetails("contourpy"))
      assertNotNull(packageManager.getPackageDetails("cycler"))
      assertNotNull(packageManager.getPackageDetails("fonttools"))

      // 5. Simulate app restart by creating a fresh PythonPackageManager and verifying persistence
      val restartedPm = PythonPackageManager(
        engine = hostPythonEngine,
        fileManager = BotFileManager(context),
        runningBotsCountProvider = { 0 },
        nativeRepository = AndroidNativeRepository(context)
      )
      val persisted = restartedPm.listInstalledPackages()
      val persistedNp = persisted.firstOrNull { it.name.equals("numpy", ignoreCase = true) }
      val persistedPd = persisted.firstOrNull { it.name.equals("pandas", ignoreCase = true) }
      val persistedPil = persisted.firstOrNull { it.name.equals("Pillow", ignoreCase = true) }
      val persistedMpl = persisted.firstOrNull { it.name.equals("matplotlib", ignoreCase = true) }
      assertNotNull(persistedNp)
      assertNotNull(persistedPd)
      assertNotNull(persistedPil)
      assertNotNull(persistedMpl)
      assertTrue(persistedNp!!.isNative)
      assertEquals("arm64-v8a", persistedNp.targetAbi)
      assertFalse(persistedNp.isCorrupted)
      assertFalse(persistedPd!!.isCorrupted)
      assertFalse(persistedMpl!!.isCorrupted)

      // 6. Reverse dependency protection: numpy cannot be uninstalled while pandas/matplotlib are installed (unless forced)
      val (blockedNpUninstall, _) = restartedPm.uninstallPackage("numpy", force = false)
      assertFalse("Expected numpy uninstall blocked while pandas/matplotlib installed", blockedNpUninstall)

      // 7. Uninstall lxml and verify its files + .so are completely removed
      val (lxmlRemoved, lxmlRemoveMsg) = restartedPm.uninstallPackage("lxml")
      assertTrue("Expected lxml uninstall success: $lxmlRemoveMsg", lxmlRemoved)
      assertFalse(File(fileManager.globalSitePackagesDir, "lxml/etree.so").exists())
      assertFalse(File(fileManager.globalSitePackagesDir, "lxml").exists())

      // 8. Verify unsupported ABI is rejected safely & OpenCV / scikit-learn return BUILD_REQUIRED_NDK
      val cvReport = restartedPm.inspectCompatibility("opencv-python")
      assertEquals(CompatibilityStatus.BUILD_REQUIRED_NDK, cvReport.status)
      val sklearnReport = restartedPm.inspectCompatibility("sklearn")
      assertEquals(CompatibilityStatus.BUILD_REQUIRED_NDK, sklearnReport.status)

      ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", arrayOf("mips64"))
      val badAbiReport = restartedPm.inspectCompatibility("lxml")
      assertEquals(CompatibilityStatus.INCOMPATIBLE_NATIVE_OR_OS, badAbiReport.status)
    } finally {
      ReflectionHelpers.setStaticField(Build::class.java, "SUPPORTED_ABIS", prevAbis)
    }
  }

  @Test
  fun templatesContainNoHardcodedSecrets() {
    BotTemplates.readyTemplates.forEach { tpl ->
      tpl.files.values.forEach { content ->
        assertFalse(content.contains("sk-"))
        assertFalse(content.contains("AIza"))
      }
      assertEquals(BotStatus.IDLE.code, BotStatus.IDLE.code)
    }
    assertEquals(6, BotTemplates.readyTemplates.size)
  }

  @Test
  fun autoDetectsAndInstallsBotDependenciesWithRegistryLog() = runBlocking {
    val resolver = BotDependencyResolver(packageManager, fileManager)
    val autoProcessManager = BotProcessManager(
      engine = hostPythonEngine,
      fileManager = fileManager,
      botDao = db.botDao(),
      logDao = db.executionLogDao(),
      dependencyResolver = resolver,
      appContext = context
    )

    val bot = repository.createBot(
      name = "Auto Deps Bot",
      description = "Detects and installs missing libraries automatically",
      iconKey = BotIconKey.WEB,
      accentIndex = 2,
      language = BotLanguage.PYTHON_3_11,
      template = BotTemplates.emptyProject
    )
    repository.writeFile(bot, "local_helper.py", "def tag(): return 'LOCAL_OK'\n")
    repository.writeFile(
      bot,
      "main.py",
      """
      |import json, os, csv
      |# import flask
      |'''
      |import fastapi
      |from pydantic import BaseModel
      |'''
      |import bs4
      |from tabulate import tabulate
      |import local_helper
      |
      |soup = bs4.BeautifulSoup('<b>AutoInstalled</b>', 'html.parser')
      |table = tabulate([[soup.b.text, local_helper.tag()]], headers=['pkg', 'local'])
      |print('DEPS_RUN_OK', os.environ.get('EXTERNAL_STORAGE_DIR', ''), table.replace('\n', '|'))
      """.trimMargin()
    )
    repository.writeFile(bot, "requirements.txt", "# pinned helper\ncolorama\n")

    val botDir = File(bot.projectPath)
    // Before install: bs4 -> beautifulsoup4, tabulate, colorama should all be MISSING
    val initialReport = resolver.scanBotDependencies(bot.id, botDir)
    assertEquals(3, initialReport.requiredCount)
    assertEquals(0, initialReport.installedCount)
    assertEquals(3, initialReport.missingCount)
    val detectedNames = initialReport.dependencies.map { it.packageName.lowercase() }.toSet()
    assertTrue(detectedNames.contains("beautifulsoup4"))
    assertTrue(detectedNames.contains("tabulate"))
    assertTrue(detectedNames.contains("colorama"))
    // Stdlib, comments, docstrings, and local modules must be excluded
    assertFalse(detectedNames.contains("json"))
    assertFalse(detectedNames.contains("os"))
    assertFalse(detectedNames.contains("flask"))
    assertFalse(detectedNames.contains("fastapi"))
    assertFalse(detectedNames.contains("local-helper"))
    assertFalse(detectedNames.contains("local_helper"))

    // Start the bot via BotProcessManager; it should auto-install missing dependencies and run the script
    autoProcessManager.startBot(bot)
    val deadline = System.currentTimeMillis() + 30_000L
    while (
      (autoProcessManager.liveStates.value[bot.id]?.isRunning == true ||
        autoProcessManager.liveStates.value[bot.id]?.finishedAt == null) &&
      System.currentTimeMillis() < deadline
    ) {
      kotlinx.coroutines.delay(150L)
    }
    val finalLiveState = autoProcessManager.liveStates.value[bot.id]
    assertFalse("Bot should finish execution cleanly", finalLiveState?.isRunning == true)

    val consoleText = finalLiveState?.consoleLines.orEmpty().joinToString("\n") { it.text }
    assertTrue("Expected bot runtime output in console: $consoleText", consoleText.contains("DEPS_RUN_OK"))
    assertTrue("Expected BeautifulSoup + local helper output in console: $consoleText", consoleText.contains("AutoInstalled"))
    assertTrue("Expected LOCAL_OK in console: $consoleText", consoleText.contains("LOCAL_OK"))

    val afterReport = resolver.scanBotDependencies(bot.id, botDir)
    assertEquals(3, afterReport.requiredCount)
    assertEquals(3, afterReport.installedCount)
    assertEquals(0, afterReport.missingCount)
    assertTrue(afterReport.dependencies.all { it.status == BotDependencyStatus.AUTO_INSTALLED })
    assertTrue(afterReport.logs.any { it.packageName.equals("beautifulsoup4", ignoreCase = true) && it.status == BotDependencyStatus.AUTO_INSTALLED })
    assertTrue(afterReport.logs.any { it.packageName.equals("tabulate", ignoreCase = true) && it.status == BotDependencyStatus.AUTO_INSTALLED })
    assertTrue(afterReport.logs.any { it.packageName.equals("colorama", ignoreCase = true) && it.status == BotDependencyStatus.AUTO_INSTALLED })

    // Verify internal dependency log file is excluded from user project file list
    val visibleFiles = fileManager.listProjectFiles(botDir).map { it.relativePath }
    assertFalse(visibleFiles.contains(BotDependencyResolver.LOG_FILENAME))

    resolver.clearBotLogs(botDir)
    val clearedReport = resolver.scanBotDependencies(bot.id, botDir)
    assertTrue(clearedReport.logs.isEmpty())
    assertEquals(3, clearedReport.installedCount)
  }

  @Test
  fun storagePermissionHelperChecksAndBuildsSettingsIntentSafely() {
    assertTrue(StoragePermissionHelper.sharedStoragePath().isNotBlank())
    assertTrue(StoragePermissionHelper.requiresAllFilesSettingsScreen())
    val perms = StoragePermissionHelper.legacyRuntimePermissions()
    assertTrue(perms.contains(android.Manifest.permission.READ_EXTERNAL_STORAGE))
    assertTrue(perms.contains(android.Manifest.permission.WRITE_EXTERNAL_STORAGE))
    val intent = StoragePermissionHelper.createAllFilesAccessIntent(context)
    assertNotNull(intent.action)
    // Should execute cleanly without throwing under Robolectric
    StoragePermissionHelper.hasFileAccessPermission(context)
  }

  @Test
  fun universalMultiRepoAndArchiveInstallationWorkflow() = runBlocking {
    val wheelBytes = buildZipBytes(
      mapOf(
        "custom_only_pkg/__init__.py" to "def hello():\n    return 'FROM_CUSTOM_PEP503'\n",
        "custom_only_pkg-1.2.3.dist-info/METADATA" to
          "Metadata-Version: 2.1\nName: custom-only-pkg\nVersion: 1.2.3\nSummary: Custom PEP 503 wheel\n"
      )
    )
    val sdistTarGzBytes = buildTarGzBytes(
      mapOf(
        "source_only_lib-2.0.1/pyproject.toml" to "[project]\nname = \"source-only-lib\"\nversion = \"2.0.1\"\ndescription = \"Pure source sdist\"\n",
        "source_only_lib-2.0.1/src/source_only_lib/__init__.py" to "def greet():\n    return 'FROM_SDIST_TAR_GZ'\n",
        "source_only_lib-2.0.1/tests/test_ignored.py" to "assert True\n"
      )
    )
    val directZipBytes = buildZipBytes(
      mapOf(
        "direct_zip_pkg-main/setup.py" to "from setuptools import setup\nsetup(name='direct-zip-pkg', version='0.5.0')\n",
        "direct_zip_pkg-main/direct_zip_pkg/__init__.py" to "def ping():\n    return 'FROM_DIRECT_ZIP'\n"
      )
    )
    val localArchiveBytes = buildTarGzBytes(
      mapOf(
        "local_mod-0.9.0/PKG-INFO" to "Metadata-Version: 2.1\nName: local-mod\nVersion: 0.9.0\nSummary: Local archive lib\n",
        "local_mod-0.9.0/local_mod/__init__.py" to "def value():\n    return 'FROM_LOCAL_ARCHIVE'\n"
      )
    )

    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/simple/custom-only-pkg/") { ex ->
      val html = "<html><body><a href=\"/files/custom_only_pkg-1.2.3-py3-none-any.whl\">custom_only_pkg-1.2.3-py3-none-any.whl</a></body></html>".toByteArray()
      ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
      ex.sendResponseHeaders(200, html.size.toLong())
      ex.responseBody.use { it.write(html) }
    }
    server.createContext("/files/custom_only_pkg-1.2.3-py3-none-any.whl") { ex ->
      ex.sendResponseHeaders(200, wheelBytes.size.toLong())
      ex.responseBody.use { it.write(wheelBytes) }
    }
    server.createContext("/simple/source-only-lib/") { ex ->
      val html = "<html><body><a href=\"../../files/source_only_lib-2.0.1.tar.gz\">source_only_lib-2.0.1.tar.gz</a></body></html>".toByteArray()
      ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
      ex.sendResponseHeaders(200, html.size.toLong())
      ex.responseBody.use { it.write(html) }
    }
    server.createContext("/files/source_only_lib-2.0.1.tar.gz") { ex ->
      ex.sendResponseHeaders(200, sdistTarGzBytes.size.toLong())
      ex.responseBody.use { it.write(sdistTarGzBytes) }
    }
    server.createContext("/direct/direct_zip_pkg-0.5.0.zip") { ex ->
      ex.sendResponseHeaders(200, directZipBytes.size.toLong())
      ex.responseBody.use { it.write(directZipBytes) }
    }
    server.start()

    try {
      val port = server.address.port
      val customSimpleUrl = "http://127.0.0.1:$port/simple"

      // 1. Repository CRUD + defaults
      val defaults = packageManager.listRepositories()
      assertTrue(defaults.any { it.id == "pypi_official" })
      assertTrue(defaults.any { it.id == "chaquopy_repo" })
      assertTrue(defaults.any { it.id == "github_auto" })

      val customRepo = packageManager.addCustomRepository("Local PEP503 Repo", customSimpleUrl)
      assertTrue(packageManager.listRepositories().any { it.id == customRepo.id && it.enabled })
      packageManager.toggleRepository(customRepo.id, false)
      assertFalse(packageManager.listRepositories().first { it.id == customRepo.id }.enabled)
      packageManager.toggleRepository(customRepo.id, true)
      assertTrue(packageManager.listRepositories().first { it.id == customRepo.id }.enabled)

      // 2. Auto-fallback when PyPI returns 404 -> install from custom PEP 503 repository
      val customRes = packageManager.installPackage("custom-only-pkg")
      assertTrue("Expected custom-only-pkg install success, got $customRes", customRes is PackageInstallResult.Success)
      val customInfo = packageManager.getPackageDetails("custom-only-pkg")
      assertNotNull(customInfo)
      assertEquals("1.2.3", customInfo?.version)
      assertTrue(customInfo?.sourceRepo?.contains("Local PEP503 Repo") == true)

      val outCustom = StringBuilder()
      val exitCustom = hostPythonEngine.executeSnippet(
        "import custom_only_pkg; print(custom_only_pkg.hello())",
        fileManager.globalSitePackagesDir,
        object : BotOutputCallback {
          override fun onStdout(text: String) { outCustom.append(text) }
          override fun onStderr(text: String) { outCustom.append(text) }
        }
      )
      assertEquals("custom_only_pkg failed: $outCustom", 0, exitCustom)
      assertTrue("Expected FROM_CUSTOM_PEP503, got $outCustom", outCustom.toString().contains("FROM_CUSTOM_PEP503"))

      // 3. pip install -i <url> for pure-Python .tar.gz source archive (sdist)
      val pipLines = mutableListOf<String>()
      terminalExecutor.executeCommand("pip install -i $customSimpleUrl source-only-lib") {
        pipLines.add(it.text)
      }
      assertTrue("Expected pip install sdist success: $pipLines", pipLines.any { it.contains("Successfully installed source-only-lib", ignoreCase = true) })
      assertFalse("tests directory must not leak into site-packages", File(fileManager.globalSitePackagesDir, "tests").exists())

      val outSdist = StringBuilder()
      val exitSdist = hostPythonEngine.executeSnippet(
        "import source_only_lib; print(source_only_lib.greet())",
        fileManager.globalSitePackagesDir,
        object : BotOutputCallback {
          override fun onStdout(text: String) { outSdist.append(text) }
          override fun onStderr(text: String) { outSdist.append(text) }
        }
      )
      assertEquals("source_only_lib failed: $outSdist", 0, exitSdist)
      assertTrue("Expected FROM_SDIST_TAR_GZ, got $outSdist", outSdist.toString().contains("FROM_SDIST_TAR_GZ"))

      // 4. Direct archive URL install (.zip)
      val directRes = packageManager.installPackage("http://127.0.0.1:$port/direct/direct_zip_pkg-0.5.0.zip")
      assertTrue("Expected direct zip install success, got $directRes", directRes is PackageInstallResult.Success)
      val outDirect = StringBuilder()
      val exitDirect = hostPythonEngine.executeSnippet(
        "import direct_zip_pkg; print(direct_zip_pkg.ping())",
        fileManager.globalSitePackagesDir,
        object : BotOutputCallback {
          override fun onStdout(text: String) { outDirect.append(text) }
          override fun onStderr(text: String) { outDirect.append(text) }
        }
      )
      assertEquals("direct_zip_pkg failed: $outDirect", 0, exitDirect)
      assertTrue("Expected FROM_DIRECT_ZIP, got $outDirect", outDirect.toString().contains("FROM_DIRECT_ZIP"))

      // 5. Local archive install
      val localRes = packageManager.installLocalArchive(ByteArrayInputStream(localArchiveBytes), "local_mod-0.9.0.tar.gz")
      assertTrue("Expected local archive install success, got $localRes", localRes is PackageInstallResult.Success)
      val outLocal = StringBuilder()
      val exitLocal = hostPythonEngine.executeSnippet(
        "import local_mod; print(local_mod.value())",
        fileManager.globalSitePackagesDir,
        object : BotOutputCallback {
          override fun onStdout(text: String) { outLocal.append(text) }
          override fun onStderr(text: String) { outLocal.append(text) }
        }
      )
      assertEquals("local_mod failed: $outLocal", 0, exitLocal)
      assertTrue("Expected FROM_LOCAL_ARCHIVE, got $outLocal", outLocal.toString().contains("FROM_LOCAL_ARCHIVE"))

      // 6. URL / Git / GitHub shorthand parser coverage
      val gitTarget = packageManager.parsePackageTarget("git+https://github.com/user/myrepo@dev")
      assertEquals("myrepo", gitTarget?.packageName)
      assertEquals("https://github.com/user/myrepo", gitTarget?.directUrl)
      assertEquals("dev", gitTarget?.gitRef)

      val ghShort = packageManager.parsePackageTarget("github:psf/requests")
      assertEquals("requests", ghShort?.packageName)
      assertEquals("https://github.com/psf/requests", ghShort?.directUrl)

      val slugShort = packageManager.parsePackageTarget("octocat/hello-py")
      assertEquals("hello-py", slugShort?.packageName)
      assertEquals("https://github.com/octocat/hello-py", slugShort?.directUrl)

      val pep508 = packageManager.parsePackageTarget("mypkg @ https://example.com/mypkg-1.0-py3-none-any.whl")
      assertEquals("mypkg", pep508?.packageName)
      assertEquals("https://example.com/mypkg-1.0-py3-none-any.whl", pep508?.directUrl)

      // 7. Remove custom repo
      packageManager.removeRepository(customRepo.id)
      assertFalse(packageManager.listRepositories().any { it.id == customRepo.id })
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun pythonCodeInRequirementsAndImportSyntaxAreResolvedSafely() = runBlocking {
    // Keyword / invalid tokens must never be treated as package names
    org.junit.Assert.assertNull(packageManager.parsePackageTarget("import"))
    org.junit.Assert.assertNull(packageManager.parsePackageTarget("import os"))
    org.junit.Assert.assertNull(packageManager.parsePackageTarget("from json import loads"))

    // Import aliases & pip install commands in single-line input must resolve cleanly
    val impBs4 = packageManager.parsePackageTarget("import bs4")
    assertEquals("beautifulsoup4", impBs4?.packageName)
    val fromPil = packageManager.parsePackageTarget("from PIL import Image")
    assertEquals("Pillow", fromPil?.packageName)
    val pipCmd = packageManager.parsePackageTarget("pip install requests==2.31.0")
    assertEquals("requests", pipCmd?.packageName)
    assertEquals("2.31.0", pipCmd?.requestedVersion)

    // Pasting full Python code into installRequirementsTxt must extract only real third-party deps
    val wheelBytes = buildZipBytes(
      mapOf(
        "code_dep_pkg/__init__.py" to "def ping():\n    return 'CODE_DEP_OK'\n",
        "code_dep_pkg-1.0.0.dist-info/METADATA" to "Metadata-Version: 2.1\nName: code-dep-pkg\nVersion: 1.0.0\n"
      )
    )
    val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/simple/code-dep-pkg/") { ex ->
      val html = "<html><body><a href=\"/files/code_dep_pkg-1.0.0-py3-none-any.whl\">code_dep_pkg-1.0.0-py3-none-any.whl</a></body></html>".toByteArray()
      ex.sendResponseHeaders(200, html.size.toLong())
      ex.responseBody.use { it.write(html) }
    }
    server.createContext("/files/code_dep_pkg-1.0.0-py3-none-any.whl") { ex ->
      ex.sendResponseHeaders(200, wheelBytes.size.toLong())
      ex.responseBody.use { it.write(wheelBytes) }
    }
    server.start()
    try {
      val repoUrl = "http://127.0.0.1:${server.address.port}/simple"
      val pythonScript = """
        |import os
        |import json
        |import asyncio
        |import code_dep_pkg
        |from code_dep_pkg import ping
        |
        |def main():
        |    print(ping())
      """.trimMargin()
      val results = packageManager.installRequirementsTxt(pythonScript, indexUrl = repoUrl)
      assertEquals("Expected exactly 1 resolved dependency result, got: $results", 1, results.size)
      assertTrue("Expected code_dep_pkg installed cleanly, got: $results", results.first() is PackageInstallResult.Success)
      assertFalse(results.any { it is PackageInstallResult.Failure && it.packageName.equals("import", ignoreCase = true) })
    } finally {
      server.stop(0)
    }
  }

  @Test
  fun termuxTerminalPythonScriptsModulesFlagsAndActiveBotLock() = runBlocking {
    // 1. Install colorama and tabulate (with --no-deps and --force-reinstall via terminal)
    val installLines = mutableListOf<String>()
    terminalExecutor.executeCommand("pip install --no-deps colorama") { installLines.add(it.text) }
    assertTrue("Expected colorama installed: $installLines", installLines.any { it.contains("Successfully installed colorama", ignoreCase = true) })

    val forceLines = mutableListOf<String>()
    terminalExecutor.executeCommand("pip install --force-reinstall colorama") { forceLines.add(it.text) }
    assertTrue("Expected colorama reinstalled: $forceLines", forceLines.any { it.contains("Successfully installed colorama", ignoreCase = true) })

    // 2. Verify live import helper
    val (impOk, impMsg) = packageManager.verifyPackageImport("colorama")
    assertTrue("Expected verifyPackageImport success: $impMsg", impOk)

    // 3. Create a bot script using sys.argv and installed package, execute via `python <script> arg1 arg2`
    val bot = repository.createBot(
      name = "CLI Runner Bot",
      description = "Runs via terminal python command",
      iconKey = BotIconKey.ROBOT,
      accentIndex = 0,
      language = BotLanguage.PYTHON_3_11,
      template = BotTemplates.emptyProject
    )
    repository.writeFile(
      bot,
      "cli_tool.py",
      "import sys, colorama\nprint('CLI_ARGS', '|'.join(sys.argv[1:]), colorama.__name__)\n"
    )

    val scriptLines = mutableListOf<String>()
    terminalExecutor.executeCommand("python ${bot.id}/cli_tool.py alpha beta") { scriptLines.add(it.text) }
    assertTrue(
      "Expected CLI script output with argv & colorama: $scriptLines",
      scriptLines.any { it.contains("CLI_ARGS alpha|beta colorama") }
    )

    // 4. Verify `python -m pip list`, `python -m json.tool`, `pip --version`, `which python`, `pwd`, `ls`, `cat`, `env`
    val modPipLines = mutableListOf<String>()
    terminalExecutor.executeCommand("python -m pip list") { modPipLines.add(it.text) }
    assertTrue("Expected colorama in python -m pip list: $modPipLines", modPipLines.any { it.contains("colorama") })

    val pipVerLines = mutableListOf<String>()
    terminalExecutor.executeCommand("pip --version") { pipVerLines.add(it.text) }
    assertTrue("Expected pip --version output: $pipVerLines", pipVerLines.any { it.contains("pip ") && it.contains("python") })

    val whichLines = mutableListOf<String>()
    terminalExecutor.executeCommand("which python") { whichLines.add(it.text) }
    assertTrue(whichLines.any { it.contains("python3.11") })

    val envLines = mutableListOf<String>()
    terminalExecutor.executeCommand("env") { envLines.add(it.text) }
    assertTrue(envLines.any { it.startsWith("PYTHONPATH=") })
    assertTrue(envLines.any { it.startsWith("MPLBACKEND=Agg") })

    val catLines = mutableListOf<String>()
    terminalExecutor.executeCommand("cat ${bot.id}/cli_tool.py") { catLines.add(it.text) }
    assertTrue(catLines.any { it.contains("CLI_ARGS") })

    // 5. Execute real Data Bot template (CSV parsing via Python 3.11)
    val dataBot = repository.createBot(
      name = "CSV Analyzer",
      description = "Real Python CSV processing",
      iconKey = BotIconKey.DATA,
      accentIndex = 3,
      language = BotLanguage.PYTHON_3_11,
      template = BotTemplates.findById("data_bot")
    )
    val dataOut = StringBuilder()
    val dataExit = hostPythonEngine.executeBot(
      "e_data", dataBot.id, File(dataBot.projectPath), "main.py", "{}", fileManager.globalSitePackagesDir,
      object : BotOutputCallback {
        override fun onStdout(text: String) { dataOut.append(text) }
        override fun onStderr(text: String) { dataOut.append(text) }
      }
    )
    assertEquals("Data Bot failed: $dataOut", 0, dataExit)
    assertTrue("Data Bot should print CSV summary: $dataOut", dataOut.toString().isNotBlank())

    // 6. Active bot lock: refuse uninstall, upgrade, and force-reinstall while runningBotsCountProvider > 0
    val lockedPm = PythonPackageManager(
      engine = hostPythonEngine,
      fileManager = fileManager,
      runningBotsCountProvider = { 1 },
      nativeRepository = AndroidNativeRepository(context)
    )
    val (uninstallAllowed, _) = lockedPm.uninstallPackage("colorama")
    assertFalse("Uninstall must be blocked while a bot is running", uninstallAllowed)
    val upgradeRes = lockedPm.installPackage("colorama", upgrade = true)
    assertTrue("Upgrade must be blocked while a bot is running", upgradeRes is PackageInstallResult.Failure)
    val forceRes = lockedPm.installPackage("colorama", forceReinstall = true)
    assertTrue("Force-reinstall must be blocked while a bot is running", forceRes is PackageInstallResult.Failure)
  }

  @Test
  fun chaquopyEngineHandlesMissingNativeRuntimeGracefullyWithoutCrashing() {
    val engine = com.example.runtime.ChaquopyPythonEngine(context)
    engine.ensureInitialized()
    val ver = engine.getPythonVersion()
    assertTrue("Expected non-empty version label", ver.isNotBlank())

    val stderr = StringBuilder()
    val code = engine.executeSnippet(
      "print('hello')",
      fileManager.globalSitePackagesDir,
      object : BotOutputCallback {
        override fun onStdout(text: String) {}
        override fun onStderr(text: String) { stderr.append(text) }
      }
    )
    assertEquals(1, code)
    assertTrue("Expected diagnostic message, got: $stderr", stderr.toString().contains("Chaquopy"))
  }

  @Test
  fun dependencyResolverIgnoresKeywordsAndMapsAliases() = kotlinx.coroutines.runBlocking {
    val botDir = File(context.filesDir, "test_dep_keywords_bot").apply {
      deleteRecursively()
      mkdirs()
    }
    File(botDir, "main.py").writeText(
      """
      import os, sys
      import import
      from from import something
      from PIL import Image
      from bs4 import BeautifulSoup
      """.trimIndent(),
      Charsets.UTF_8
    )
    File(botDir, "requirements.txt").writeText(
      """
      import requests
      pip install colorama
      # comment
      """.trimIndent(),
      Charsets.UTF_8
    )

    val resolver = BotDependencyResolver(packageManager, fileManager)
    val report = resolver.scanBotDependencies("kw_bot", botDir)
    val names = report.dependencies.map { it.packageName.lowercase() }
    assertFalse("Keyword 'import' must never be detected: $names", "import" in names)
    assertFalse("Keyword 'from' must never be detected: $names", "from" in names)
    assertFalse("CLI 'pip' must never be detected: $names", "pip" in names)
    assertTrue("Expected Pillow in detected deps: $names", "pillow" in names)
    assertTrue("Expected beautifulsoup4 in detected deps: $names", "beautifulsoup4" in names)
    assertTrue("Expected requests in detected deps: $names", "requests" in names)
    assertTrue("Expected colorama in detected deps: $names", "colorama" in names)
  }

  private fun buildZipBytes(entries: Map<String, String>): ByteArray {
    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zos ->
      entries.forEach { (name, content) ->
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
      }
    }
    return baos.toByteArray()
  }

  private fun buildTarGzBytes(entries: Map<String, String>): ByteArray {
    val baos = ByteArrayOutputStream()
    GZIPOutputStream(baos).use { gz ->
      entries.forEach { (name, content) ->
        val data = content.toByteArray(Charsets.UTF_8)
        val header = ByteArray(512)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))
        "0000644\u0000".toByteArray(Charsets.US_ASCII).copyInto(header, 100)
        "0000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(header, 108)
        "0000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(header, 116)
        val sizeOctal = data.size.toString(8).padStart(11, '0') + "\u0000"
        sizeOctal.toByteArray(Charsets.US_ASCII).copyInto(header, 124)
        "14000000000\u0000".toByteArray(Charsets.US_ASCII).copyInto(header, 136)
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        header[156] = '0'.code.toByte()
        "ustar\u000000".toByteArray(Charsets.US_ASCII).copyInto(header, 257)
        val checksum = header.sumOf { it.toInt() and 0xFF }
        val chkStr = checksum.toString(8).padStart(6, '0') + "\u0000 "
        chkStr.toByteArray(Charsets.US_ASCII).copyInto(header, 148)
        gz.write(header)
        gz.write(data)
        val rem = data.size % 512
        if (rem != 0) gz.write(ByteArray(512 - rem))
      }
      gz.write(ByteArray(1024))
    }
    return baos.toByteArray()
  }
}
