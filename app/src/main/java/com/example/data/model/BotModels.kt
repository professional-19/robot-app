package com.example.data.model

enum class BotStatus(val code: String, val arabicLabel: String) {
  IDLE("IDLE", "جاهز"),
  RUNNING("RUNNING", "نشط"),
  STOPPED("STOPPED", "متوقف"),
  ERROR("ERROR", "خطأ");

  companion object {
    fun fromCode(code: String): BotStatus =
      entries.firstOrNull { it.code == code } ?: IDLE
  }
}

enum class BotLanguage(val code: String, val displayName: String, val runtimeBadge: String) {
  PYTHON_3_11("PYTHON_3_11", "Python 3.11", "CPython 3.11");

  companion object {
    fun fromCode(code: String): BotLanguage =
      entries.firstOrNull { it.code == code } ?: PYTHON_3_11
  }
}

enum class BotIconKey(val key: String, val arabicLabel: String) {
  ROBOT("ROBOT", "روبوت"),
  FILE("FILE", "ملفات"),
  WEB("WEB", "ويب"),
  API("API", "واجهة برمجية"),
  TELEGRAM("TELEGRAM", "تيليجرام"),
  AI("AI", "ذكاء اصطناعي"),
  DATA("DATA", "بيانات"),
  TERMINAL("TERMINAL", "أتمتة");

  companion object {
    fun fromKey(key: String): BotIconKey =
      entries.firstOrNull { it.key == key } ?: ROBOT
  }
}

data class ProjectFileItem(
  val relativePath: String,
  val name: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val lastModified: Long,
  val depth: Int
)

data class PythonPackageInfo(
  val name: String,
  val version: String,
  val summary: String,
  val isUserInstalled: Boolean,
  val isBundledCore: Boolean = !isUserInstalled,
  val latestVersion: String? = null,
  val hasUpdate: Boolean = false,
  val sizeBytes: Long = 0L,
  val dependencies: List<String> = emptyList(),
  val wheelFilename: String? = null,
  val isCorrupted: Boolean = false,
  val isNative: Boolean = false,
  val targetAbi: String? = null,
  val sha256: String? = null,
  val sourceRepo: String? = null
)

enum class CompatibilityStatus(val arabicBadge: String) {
  PURE_PYTHON_COMPATIBLE("متوافق (Pure-Python)"),
  ANDROID_NATIVE_REPO("متوافق مع Android ABI (Native)"),
  ALREADY_INSTALLED("مثبتة بالفعل"),
  BUILD_REQUIRED_NDK("يتطلب بناء NDK لـ Python 3.11"),
  CHAQUOPY_BUILD_TIME_NATIVE("Native (يتطلب إدماج Chaquopy)"),
  PYTHON_VERSION_MISMATCH("تعارض إصدار Python 3.11"),
  INCOMPATIBLE_NATIVE_OR_OS("غير متوافق مع Android"),
  NOT_FOUND("غير موجود في المستودعات"),
  NETWORK_ERROR("خطأ اتصال")
}

data class PackageCompatibilityReport(
  val packageName: String,
  val requestedVersion: String?,
  val latestVersion: String?,
  val summary: String,
  val author: String = "",
  val license: String = "",
  val requiresPython: String = "",
  val status: CompatibilityStatus,
  val pureWheelUrl: String? = null,
  val pureWheelFilename: String? = null,
  val nativeAssetPath: String? = null,
  val expectedSha256: String? = null,
  val expectedAbi: String? = null,
  val minApiLevel: Int = 21,
  val importCheck: String = "",
  val chaquopyWheelMatch: String? = null,
  val sourceRepo: String = "PyPI",
  val isSourceArchive: Boolean = false,
  val reason: String = "",
  val alternative: String = "",
  val dependencies: List<String> = emptyList()
)

data class NativeRepoCatalogItem(
  val name: String,
  val version: String,
  val summary: String,
  val supportedAbis: List<String>,
  val sizeBytes: Long,
  val minApiLevel: Int,
  val isAvailableForDevice: Boolean,
  val requiresNdkBuild: Boolean,
  val isSupportLib: Boolean = false,
  val reason: String = "",
  val alternative: String = ""
)

data class PythonEnvironmentInfo(
  val pythonVersion: String = "3.11",
  val androidApiLevel: Int = 0,
  val primaryAbi: String = "",
  val supportedAbis: List<String> = emptyList(),
  val sitePackagesPath: String = "",
  val wheelCachePath: String = "",
  val pythonPath: String = "",
  val totalPackagesCount: Int = 0,
  val centralPackagesCount: Int = 0,
  val bundledPackagesCount: Int = 0,
  val nativePackagesCount: Int = 0,
  val nativeCatalogCount: Int = 0,
  val totalSizeBytes: Long = 0L,
  val cacheSizeBytes: Long = 0L,
  val updatesAvailableCount: Int = 0,
  val incompatibleCount: Int = 0,
  val conflicts: List<String> = emptyList(),
  val isHealthy: Boolean = true
)

data class PackageAuditEntry(
  val id: String,
  val timestamp: Long,
  val action: String,
  val packageName: String,
  val version: String,
  val success: Boolean,
  val message: String
)

enum class TerminalLineKind {
  COMMAND, STDOUT, SUCCESS, WARNING, ERROR
}

data class PipTerminalLine(
  val text: String,
  val kind: TerminalLineKind = TerminalLineKind.STDOUT,
  val timestamp: Long = System.currentTimeMillis()
)

data class LiveExecutionState(
  val botId: String,
  val executionId: String,
  val isRunning: Boolean,
  val startedAt: Long,
  val finishedAt: Long? = null,
  val exitCode: Int? = null,
  val statusLabel: String = "قيد التشغيل",
  val consoleLines: List<ConsoleLine> = emptyList()
)

data class ConsoleLine(
  val text: String,
  val isError: Boolean = false,
  val timestamp: Long = System.currentTimeMillis()
)

sealed interface PackageInstallResult {
  data class Success(val packageName: String, val version: String, val details: String) : PackageInstallResult
  data class AndroidLimitation(val packageName: String, val reason: String, val alternative: String) : PackageInstallResult
  data class Failure(val packageName: String, val error: String) : PackageInstallResult
}

enum class BotDependencyStatus(val arabicLabel: String) {
  INSTALLED("مثبتة"),
  AUTO_INSTALLED("تم التثبيت تلقائياً"),
  MISSING("غير مثبتة"),
  FAILED("فشل التثبيت"),
  INCOMPATIBLE("غير متوافقة")
}

data class BotDetectedDependency(
  val importName: String,
  val packageName: String,
  val status: BotDependencyStatus,
  val installedVersion: String? = null,
  val sourceFiles: List<String> = emptyList(),
  val notes: String = ""
)

data class BotDependencyLogEntry(
  val id: String,
  val timestamp: Long,
  val packageName: String,
  val importName: String,
  val status: BotDependencyStatus,
  val version: String = "",
  val source: String = "",
  val message: String = ""
)

data class BotDependencyReport(
  val botId: String,
  val scannedAt: Long,
  val dependencies: List<BotDetectedDependency>,
  val logs: List<BotDependencyLogEntry>
) {
  val requiredCount: Int get() = dependencies.size
  val installedCount: Int
    get() = dependencies.count {
      it.status == BotDependencyStatus.INSTALLED || it.status == BotDependencyStatus.AUTO_INSTALLED
    }
  val missingCount: Int
    get() = dependencies.count {
      it.status == BotDependencyStatus.MISSING ||
        it.status == BotDependencyStatus.FAILED ||
        it.status == BotDependencyStatus.INCOMPATIBLE
    }
  val installedList: List<BotDetectedDependency>
    get() = dependencies.filter {
      it.status == BotDependencyStatus.INSTALLED || it.status == BotDependencyStatus.AUTO_INSTALLED
    }
  val missingList: List<BotDetectedDependency>
    get() = dependencies.filter {
      it.status == BotDependencyStatus.MISSING ||
        it.status == BotDependencyStatus.FAILED ||
        it.status == BotDependencyStatus.INCOMPATIBLE
    }
}

enum class PackageRepoType(val arabicLabel: String) {
  PYPI_JSON("PyPI JSON"),
  SIMPLE_INDEX("مستودع PEP 503 Simple"),
  CHAQUOPY("مستودع Chaquopy"),
  GITHUB_SEARCH("بحث GitHub التلقائي")
}

data class CustomPackageRepository(
  val id: String,
  val name: String,
  val url: String,
  val type: PackageRepoType = PackageRepoType.SIMPLE_INDEX,
  val enabled: Boolean = true,
  val isBuiltIn: Boolean = false
)


