package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BotFactoryApp
import com.example.data.db.BotEntity
import com.example.data.db.ExecutionLogEntity
import com.example.data.model.BotDependencyReport
import com.example.data.model.BotIconKey
import com.example.data.model.BotLanguage
import com.example.data.model.BotStatus
import com.example.data.model.CustomPackageRepository
import com.example.data.model.LiveExecutionState
import com.example.data.model.NativeRepoCatalogItem
import com.example.data.model.PackageAuditEntry
import com.example.data.model.PackageCompatibilityReport
import com.example.data.model.PackageInstallResult
import com.example.data.model.PackageRepoType
import com.example.data.model.PipTerminalLine
import com.example.data.model.ProjectFileItem
import com.example.data.model.PythonEnvironmentInfo
import com.example.data.model.PythonPackageInfo
import com.example.data.model.TerminalLineKind
import com.example.data.templates.BotTemplateSpec
import com.example.runtime.StoragePermissionHelper
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardStats(
  val totalBots: Int = 0,
  val activeBots: Int = 0,
  val stoppedBots: Int = 0
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
  private val app = application as BotFactoryApp
  private val repository = app.botRepository
  private val processManager = app.processManager
  private val packageManager = app.packageManager
  private val dependencyResolver = app.dependencyResolver
  private val pipTerminalExecutor = app.pipTerminalExecutor
  private val themePreferences = app.themePreferences

  val allBots: StateFlow<List<BotEntity>> = repository.allBots
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val recentBots: StateFlow<List<BotEntity>> = repository.recentBots
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val liveStates: StateFlow<Map<String, LiveExecutionState>> = processManager.liveStates

  val isDarkTheme: StateFlow<Boolean> = themePreferences.isDarkTheme
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

  val isAutoSaveEnabled: StateFlow<Boolean> = themePreferences.isAutoSaveEnabled
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

  val stats: StateFlow<DashboardStats> = combine(allBots, liveStates) { bots, live ->
    val active = bots.count { bot ->
      live[bot.id]?.isRunning == true || bot.status == BotStatus.RUNNING.code
    }
    DashboardStats(
      totalBots = bots.size,
      activeBots = active,
      stoppedBots = (bots.size - active).coerceAtLeast(0)
    )
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardStats())

  private val _packages = MutableStateFlow<List<PythonPackageInfo>>(emptyList())
  val packages: StateFlow<List<PythonPackageInfo>> = _packages.asStateFlow()

  private val _envInfo = MutableStateFlow(PythonEnvironmentInfo())
  val envInfo: StateFlow<PythonEnvironmentInfo> = _envInfo.asStateFlow()

  private val _isPackagesLoading = MutableStateFlow(false)
  val isPackagesLoading: StateFlow<Boolean> = _isPackagesLoading.asStateFlow()

  private val _installProgress = MutableStateFlow<Pair<String, Float>?>(null)
  val installProgress: StateFlow<Pair<String, Float>?> = _installProgress.asStateFlow()

  private val _searchResult = MutableStateFlow<PackageCompatibilityReport?>(null)
  val searchResult: StateFlow<PackageCompatibilityReport?> = _searchResult.asStateFlow()

  private val _packageLogs = MutableStateFlow<List<PackageInstallResult>>(emptyList())
  val packageLogs: StateFlow<List<PackageInstallResult>> = _packageLogs.asStateFlow()

  private val _auditLogs = MutableStateFlow<List<PackageAuditEntry>>(emptyList())
  val auditLogs: StateFlow<List<PackageAuditEntry>> = _auditLogs.asStateFlow()

  private val _blockedAttempts = MutableStateFlow<List<Pair<String, String>>>(emptyList())
  val blockedAttempts: StateFlow<List<Pair<String, String>>> = _blockedAttempts.asStateFlow()

  private val _nativeCatalog = MutableStateFlow<List<NativeRepoCatalogItem>>(emptyList())
  val nativeCatalog: StateFlow<List<NativeRepoCatalogItem>> = _nativeCatalog.asStateFlow()

  private val _repositories = MutableStateFlow<List<CustomPackageRepository>>(emptyList())
  val repositories: StateFlow<List<CustomPackageRepository>> = _repositories.asStateFlow()

  private val _terminalLines = MutableStateFlow(
    listOf(
      PipTerminalLine("Bot Factory Global Python Terminal (CPython 3.11)", TerminalLineKind.SUCCESS),
      PipTerminalLine("Type 'help' for pip & python commands.", TerminalLineKind.STDOUT)
    )
  )
  val terminalLines: StateFlow<List<PipTerminalLine>> = _terminalLines.asStateFlow()

  private val _isTerminalRunning = MutableStateFlow(false)
  val isTerminalRunning: StateFlow<Boolean> = _isTerminalRunning.asStateFlow()

  private val _pythonVersion = MutableStateFlow("3.11")
  val pythonVersion: StateFlow<String> = _pythonVersion.asStateFlow()

  private val _botDependencyReports = MutableStateFlow<Map<String, BotDependencyReport>>(emptyMap())
  val botDependencyReports: StateFlow<Map<String, BotDependencyReport>> = _botDependencyReports.asStateFlow()

  private val _isBotDepsSyncing = MutableStateFlow(false)
  val isBotDepsSyncing: StateFlow<Boolean> = _isBotDepsSyncing.asStateFlow()

  private val _hasStoragePermission = MutableStateFlow(StoragePermissionHelper.hasFileAccessPermission(app))
  val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

  private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 10)
  val toastEvents = _toastEvents.asSharedFlow()

  init {
    refreshPackages()
  }

  fun observeBot(botId: String): Flow<BotEntity?> = repository.observeBot(botId)
  fun observeLogs(botId: String): Flow<List<ExecutionLogEntity>> = repository.observeLogs(botId)

  fun toggleTheme(dark: Boolean) {
    viewModelScope.launch { themePreferences.setDarkTheme(dark) }
  }

  fun setAutoSave(enabled: Boolean) {
    viewModelScope.launch { themePreferences.setAutoSaveEnabled(enabled) }
  }

  fun createBot(
    name: String,
    description: String,
    iconKey: BotIconKey,
    accentIndex: Int,
    language: BotLanguage,
    template: BotTemplateSpec,
    onCreated: (BotEntity) -> Unit
  ) {
    viewModelScope.launch {
      val created = repository.createBot(name, description, iconKey, accentIndex, language, template)
      _toastEvents.tryEmit("تم إنشاء الروبوت \"${created.name}\"")
      onCreated(created)
    }
  }

  fun runBot(bot: BotEntity) {
    processManager.startBot(bot)
  }

  fun stopBot(botId: String) {
    processManager.stopBot(botId)
  }

  fun restartBot(bot: BotEntity) {
    processManager.restartBot(bot)
  }

  fun clearConsole(botId: String) {
    processManager.clearConsole(botId)
  }

  fun trustBot(botId: String) {
    viewModelScope.launch {
      repository.trustImportedBot(botId)
    }
  }

  fun duplicateBot(bot: BotEntity) {
    viewModelScope.launch {
      val copy = repository.duplicateBot(bot)
      _toastEvents.tryEmit("تم نسخ الروبوت إلى \"${copy.name}\"")
    }
  }

  fun renameBot(botId: String, newName: String) {
    viewModelScope.launch {
      repository.renameBot(botId, newName)
      _toastEvents.tryEmit("تم تغيير اسم الروبوت")
    }
  }

  fun updateBotSettings(botId: String, entryPoint: String, timeoutSeconds: Int, settingsJson: String) {
    viewModelScope.launch {
      repository.updateBotSettings(botId, entryPoint, timeoutSeconds, settingsJson)
      _toastEvents.tryEmit("تم حفظ إعدادات الروبوت")
    }
  }

  fun deleteBot(bot: BotEntity, onDeleted: () -> Unit = {}) {
    viewModelScope.launch {
      repository.deleteBot(bot)
      _toastEvents.tryEmit("تم حذف الروبوت وملفاته")
      onDeleted()
    }
  }

  fun clearBotLogs(botId: String) {
    viewModelScope.launch {
      repository.clearBotLogs(botId)
      _toastEvents.tryEmit("تم مسح سجل التشغيل")
    }
  }

  fun importBotFromZip(uri: Uri, onImported: (BotEntity) -> Unit = {}) {
    viewModelScope.launch {
      runCatching {
        repository.importBotFromZip(uri)
      }.onSuccess { bot ->
        _toastEvents.tryEmit("تم استيراد \"${bot.name}\" بنجاح (يتطلب مراجعة الأمان قبل التشغيل)")
        onImported(bot)
      }.onFailure { err ->
        _toastEvents.tryEmit("فشل الاستيراد: ${err.message ?: "ملف ZIP غير صالح"}")
      }
    }
  }

  fun exportBotToZip(bot: BotEntity, uri: Uri) {
    viewModelScope.launch {
      runCatching {
        repository.exportBotToZip(bot, uri)
      }.onSuccess {
        _toastEvents.tryEmit("تم تصدير \"${bot.name}\" إلى ZIP بنجاح")
      }.onFailure { err ->
        _toastEvents.tryEmit("فشل التصدير: ${err.message}")
      }
    }
  }

  suspend fun listBotFiles(bot: BotEntity): List<ProjectFileItem> = repository.listFiles(bot)
  suspend fun readBotFile(bot: BotEntity, relPath: String): String = repository.readFile(bot, relPath)
  suspend fun writeBotFile(bot: BotEntity, relPath: String, content: String) = repository.writeFile(bot, relPath, content)
  suspend fun createBotFile(bot: BotEntity, relPath: String): Boolean = repository.createFile(bot, relPath)
  suspend fun createBotDir(bot: BotEntity, relPath: String): Boolean = repository.createDirectory(bot, relPath)
  suspend fun deleteBotFileEntry(bot: BotEntity, relPath: String): Boolean = repository.deleteFileEntry(bot, relPath)
  suspend fun renameBotFileEntry(bot: BotEntity, oldRel: String, newName: String): String? =
    repository.renameFileEntry(bot, oldRel, newName)
  suspend fun importFileIntoBot(bot: BotEntity, uri: Uri): String = repository.importFileIntoBot(bot, uri)
  suspend fun exportFileFromBot(bot: BotEntity, relPath: String, uri: Uri) =
    repository.exportFileFromBot(bot, relPath, uri)

  fun refreshPackages() {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  private suspend fun refreshEnvironmentInternal() {
    runCatching {
      _pythonVersion.value = app.pythonEngine.getPythonVersion()
    }
    _packages.value = packageManager.listInstalledPackages()
    _envInfo.value = packageManager.getEnvironmentInfo()
    _nativeCatalog.value = packageManager.getNativeRepoCatalog()
    _repositories.value = packageManager.listRepositories()
    _auditLogs.value = packageManager.getAuditLogs()
    _blockedAttempts.value = packageManager.getBlockedAttempts()
  }

  fun searchPyPi(query: String) {
    if (query.isBlank()) return
    viewModelScope.launch {
      _isPackagesLoading.value = true
      _installProgress.value = "جارٍ البحث عبر جميع المستودعات عن $query..." to 0.35f
      _searchResult.value = packageManager.searchPyPi(query)
      _installProgress.value = null
      _isPackagesLoading.value = false
    }
  }

  fun addCustomRepository(name: String, url: String, type: PackageRepoType? = null) {
    val cleanUrl = url.trim()
    if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
      _toastEvents.tryEmit("يرجى إدخال رابط مستودع يبدأ بـ https:// أو http://")
      return
    }
    val added = packageManager.addCustomRepository(name, cleanUrl, type)
    _repositories.value = packageManager.listRepositories()
    _toastEvents.tryEmit("تمت إضافة المستودع: ${added.name}")
  }

  fun toggleRepository(repoId: String, enabled: Boolean) {
    packageManager.toggleRepository(repoId, enabled)
    _repositories.value = packageManager.listRepositories()
  }

  fun removeRepository(repoId: String) {
    packageManager.removeRepository(repoId)
    _repositories.value = packageManager.listRepositories()
    _toastEvents.tryEmit("تم حذف المستودع المخصص")
  }

  fun installLocalArchive(uri: Uri) {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      val fileName = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
          if (c.moveToFirst()) c.getString(0) else null
        }
      }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "package.whl"

      val res = runCatching {
        app.contentResolver.openInputStream(uri)?.use { stream ->
          packageManager.installLocalArchive(stream, fileName) { msg, pct ->
            _installProgress.value = msg to pct
          }
        } ?: PackageInstallResult.Failure(fileName, "تعذر فتح الملف المحدد.")
      }.getOrElse { err ->
        PackageInstallResult.Failure(fileName, err.message ?: "خطأ في قراءة الملف")
      }
      _packageLogs.value = listOf(res) + _packageLogs.value
      _installProgress.value = null
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  fun clearSearchResult() {
    _searchResult.value = null
  }

  fun installPackage(spec: String) {
    if (spec.isBlank()) return
    if (spec.contains('\n')) {
      installRequirements(spec)
      return
    }
    viewModelScope.launch {
      _isPackagesLoading.value = true
      val res = packageManager.installPackage(spec, upgrade = false) { msg, pct ->
        _installProgress.value = msg to pct
      }
      _packageLogs.value = listOf(res) + _packageLogs.value
      _installProgress.value = null
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  fun updatePackage(name: String) {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      val res = packageManager.updatePackage(name) { msg, pct ->
        _installProgress.value = msg to pct
      }
      _packageLogs.value = listOf(res) + _packageLogs.value
      _installProgress.value = null
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  fun checkForUpdates() {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      _installProgress.value = "جارٍ فحص التحديثات على PyPI..." to 0.4f
      val updates = packageManager.checkForUpdates()
      _installProgress.value = null
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
      if (updates.isEmpty()) {
        _toastEvents.tryEmit("جميع المكتبات المثبتة محدثة لأحدث إصدار")
      } else {
        _toastEvents.tryEmit("تتوفر تحديثات لـ ${updates.size} مكتبة")
      }
    }
  }

  fun repairPackage(name: String) {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      _installProgress.value = "جارٍ إصلاح وإعادة تثبيت $name..." to 0.5f
      val res = packageManager.repairPackage(name)
      _packageLogs.value = listOf(res) + _packageLogs.value
      _installProgress.value = null
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  fun installRequirements(content: String) {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      val results = packageManager.installRequirementsTxt(content) { msg, pct ->
        _installProgress.value = msg to pct
      }
      _packageLogs.value = results + _packageLogs.value
      _installProgress.value = null
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  fun uninstallPackage(name: String, force: Boolean = false) {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      val (ok, msg) = packageManager.uninstallPackage(name, force = force)
      _toastEvents.tryEmit(msg)
      if (!ok) {
        _packageLogs.value = listOf(PackageInstallResult.Failure(name, msg)) + _packageLogs.value
      }
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  fun resetGlobalEnvironment() {
    viewModelScope.launch {
      _isPackagesLoading.value = true
      val msg = packageManager.resetGlobalEnvironment()
      _toastEvents.tryEmit(msg)
      refreshEnvironmentInternal()
      _isPackagesLoading.value = false
    }
  }

  fun clearWheelCache() {
    viewModelScope.launch {
      val freed = packageManager.clearWheelCache()
      refreshEnvironmentInternal()
      _toastEvents.tryEmit("تم تنظيف ذاكرة الحزم (${freed / 1024} KB)")
    }
  }

  fun runTerminalCommand(command: String) {
    val clean = command.trim()
    if (clean.isEmpty()) return
    if (clean.equals("clear", ignoreCase = true) || clean.equals("cls", ignoreCase = true)) {
      clearTerminal()
      return
    }
    viewModelScope.launch {
      _isTerminalRunning.value = true
      pipTerminalExecutor.executeCommand(clean) { line ->
        _terminalLines.update { (it + line).takeLast(500) }
      }
      refreshEnvironmentInternal()
      _isTerminalRunning.value = false
    }
  }

  fun clearTerminal() {
    _terminalLines.value = listOf(
      PipTerminalLine("Terminal cleared. Connected to Global Python ${_pythonVersion.value}.", TerminalLineKind.STDOUT)
    )
  }

  fun clearPackageLogs() {
    _packageLogs.value = emptyList()
  }

  fun refreshStoragePermission() {
    _hasStoragePermission.value = StoragePermissionHelper.hasFileAccessPermission(app)
  }

  fun scanBotDependencies(bot: BotEntity) {
    viewModelScope.launch {
      val report = dependencyResolver.scanBotDependencies(bot.id, File(bot.projectPath))
      _botDependencyReports.update { it + (bot.id to report) }
    }
  }

  fun autoInstallBotDependencies(bot: BotEntity) {
    viewModelScope.launch {
      _isBotDepsSyncing.value = true
      val report = dependencyResolver.autoInstallMissingDependencies(bot.id, File(bot.projectPath))
      _botDependencyReports.update { it + (bot.id to report) }
      refreshEnvironmentInternal()
      _isBotDepsSyncing.value = false
      val msg = when {
        report.requiredCount == 0 -> "لا يتطلب كود هذا الروبوت مكتبات خارجية"
        report.missingCount == 0 -> "تم التحقق وتثبيت جميع مكتبات الروبوت (${report.installedCount}/${report.requiredCount})"
        else -> "تم تثبيت ${report.installedCount} مكتبة، وبقي ${report.missingCount} مكتبة تحتاج مراجعة"
      }
      _toastEvents.tryEmit(msg)
    }
  }

  fun clearBotDependencyLogs(bot: BotEntity) {
    viewModelScope.launch {
      dependencyResolver.clearBotLogs(File(bot.projectPath))
      scanBotDependencies(bot)
      _toastEvents.tryEmit("تم مسح سجل مكتبات الروبوت")
    }
  }
}
