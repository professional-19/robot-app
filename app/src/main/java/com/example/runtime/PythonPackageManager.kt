package com.example.runtime

import android.os.Build
import com.example.data.model.CompatibilityStatus
import com.example.data.model.CustomPackageRepository
import com.example.data.model.NativeRepoCatalogItem
import com.example.data.model.PackageAuditEntry
import com.example.data.model.PackageCompatibilityReport
import com.example.data.model.PackageInstallResult
import com.example.data.model.PackageRepoType
import com.example.data.model.PythonEnvironmentInfo
import com.example.data.model.PythonPackageInfo
import com.example.data.storage.BotFileManager
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class PythonPackageManager(
  private val engine: PythonExecutionEngine,
  private val fileManager: BotFileManager,
  private val runningBotsCountProvider: () -> Int = { 0 },
  private val nativeRepository: AndroidNativeRepository? = null
) {
  private val envMutex = Mutex()

  private val httpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(45, TimeUnit.SECONDS)
    .build()

  private val registryFile: File
    get() = File(fileManager.globalSitePackagesDir, ".botfactory_global_packages.json")

  private val backupRegistryFile: File
    get() = File(fileManager.globalSitePackagesDir, ".botfactory_global_packages.bak.json")

  private val auditFile: File
    get() = File(fileManager.globalSitePackagesDir, ".botfactory_package_audit.json")

  private val blockedFile: File
    get() = File(fileManager.globalSitePackagesDir, ".botfactory_blocked_packages.json")

  private val reposConfigFile: File
    get() = File(
      fileManager.botsRootDir.parentFile ?: fileManager.globalSitePackagesDir,
      ".botfactory_package_repos.json"
    )

  private val repoClient: PackageRepositoryClient by lazy {
    PackageRepositoryClient(httpClient = httpClient, reposConfigFile = reposConfigFile)
  }

  private val latestCache = mutableMapOf<String, String>()

  private val nativeExplanations = mapOf(
    "numpy" to Pair(
      "تتضمن مصفوفات بلغة C/Fortran وتتطلب ثنائيات .so مجمعة لـ Android NDK.",
      "أضف install(\"numpy\") في chaquopy { pip { ... } } ثم أعد بناء APK، أو استخدم math و statistics المدمجتين للعمليات البسيطة."
    ),
    "pandas" to Pair(
      "تعتمد على إضافات Cython/C++ ومكتبة NumPy الأصلية.",
      "أضف install(\"pandas\") في إعدادات Chaquopy أثناء البناء، أو استخدم csv + collections + tabulate للبيانات الجدولية."
    ),
    "scipy" to Pair(
      "مكتبة حسابات علمية تعتمد على شيفرة C/Fortran مجمعة.",
      "أضفها في Chaquopy وقت البناء أو استخدم مكتبات Pure-Python مثل mpmath أو statistics."
    ),
    "pillow" to Pair(
      "تعتمد على مكتبات معالجة صور أصلية بلغة C (libjpeg / zlib / libpng).",
      "أضف install(\"pillow\") في Chaquopy أثناء بناء التطبيق، أو استخدم pypng لمعالجة PNG بـ Pure-Python."
    ),
    "pil" to Pair(
      "تعتمد على مكتبات صور أصلية بلغة C.",
      "أضف install(\"pillow\") في Chaquopy أثناء بناء التطبيق."
    ),
    "lxml" to Pair(
      "تعتمد على libxml2 و libxslt الأصليتين بلغة C.",
      "استخدم beautifulsoup4 مع html.parser المدمج في Python 3.11 (Pure-Python بالكامل)."
    ),
    "cryptography" to Pair(
      "تحتوي على وحدات Rust و OpenSSL C الأصلية.",
      "استخدم hashlib و hmac المدمجتين أو مكتبات Pure-Python مثل rsa / pycryptodome في Chaquopy."
    ),
    "opencv-python" to Pair(
      "مكتبة رؤية حاسوبية C++ ضخمة مجمعة لكل معمارية ABI.",
      "تتطلب تضميناً مسبقاً أو معالجة عبر Android CameraX/ML Kit."
    ),
    "torch" to Pair(
      "تتطلب ثنائيات PyTorch C++ الضخمة غير المدعومة عبر PyPI على أندرويد.",
      "استخدم واجهات HTTP REST للاتصال بنماذج الذكاء الاصطناعي أو TensorFlow Lite."
    ),
    "tensorflow" to Pair(
      "تتطلب محرك C++ مجمّعاً غير متاح كـ Pure-Python.",
      "استخدم LiteRT/TFLite على أندرويد أو استدعاءات REST API."
    )
  )

  fun supportedAbis(): List<String> =
    Build.SUPPORTED_ABIS?.toList()?.takeIf { it.isNotEmpty() } ?: listOf("arm64-v8a", "armeabi-v7a")

  fun primaryAbi(): String = supportedAbis().firstOrNull() ?: "arm64-v8a"

  suspend fun listInstalledPackages(): List<PythonPackageInfo> = withContext(Dispatchers.IO) {
    val result = mutableListOf<PythonPackageInfo>()
    val seen = mutableSetOf<String>()

    val reg = readJsonObject(registryFile)
    for (key in reg.keys()) {
      val obj = reg.optJSONObject(key) ?: continue
      val name = obj.optString("name", key)
      val norm = normalizeName(name)
      seen.add(norm)
      val version = obj.optString("version", "0.0.0")
      val latest = latestCache[norm]
      val hasUpdate = latest != null && compareVersions(latest, version) > 0
      val filesArr = obj.optJSONArray("files") ?: JSONArray()
      val isCorrupted = checkFilesCorrupted(filesArr)
      val depsArr = obj.optJSONArray("dependencies") ?: JSONArray()
      val deps = (0 until depsArr.length()).mapNotNull { depsArr.optString(it).takeIf { s -> s.isNotBlank() } }

      result.add(
        PythonPackageInfo(
          name = name,
          version = version,
          summary = obj.optString("summary", "مكتبة مثبتة في البيئة المركزية"),
          isUserInstalled = true,
          isBundledCore = false,
          latestVersion = latest,
          hasUpdate = hasUpdate,
          sizeBytes = obj.optLong("sizeBytes", 0L),
          dependencies = deps,
          wheelFilename = obj.optString("wheel").takeIf { it.isNotBlank() },
          isCorrupted = isCorrupted,
          isNative = obj.optBoolean("isNative", false),
          targetAbi = obj.optString("targetAbi").takeIf { it.isNotBlank() },
          sha256 = obj.optString("sha256").takeIf { it.isNotBlank() },
          sourceRepo = obj.optString("sourceRepo").takeIf { it.isNotBlank() }
        )
      )
    }

    runCatching {
      val rawJson = engine.listInstalledPackagesJson(fileManager.globalSitePackagesDir)
      val arr = JSONArray(rawJson)
      for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        val name = obj.optString("name")
        val norm = normalizeName(name)
        if (name.isNotBlank() && seen.add(norm)) {
          val isUser = obj.optBoolean("is_user_installed", false)
          val reqsArr = obj.optJSONArray("requires") ?: JSONArray()
          val deps = (0 until reqsArr.length()).mapNotNull { reqsArr.optString(it).takeIf { s -> s.isNotBlank() } }
          result.add(
            PythonPackageInfo(
              name = name,
              version = obj.optString("version", ""),
              summary = obj.optString("summary", ""),
              isUserInstalled = isUser,
              isBundledCore = !isUser,
              dependencies = deps
            )
          )
        }
      }
    }

    result.sortedWith(compareBy<PythonPackageInfo> { !it.isUserInstalled }.thenBy { it.name.lowercase() })
  }

  suspend fun getEnvironmentInfo(): PythonEnvironmentInfo = withContext(Dispatchers.IO) {
    val pkgs = listInstalledPackages()
    val pyVer = runCatching { engine.getPythonVersion() }.getOrElse { "3.11" }
    val conflicts = runCatching {
      val arr = JSONArray(engine.checkEnvironmentConflictsJson(fileManager.globalSitePackagesDir))
      (0 until arr.length()).map { arr.getString(it) }
    }.getOrElse { emptyList() }

    val centralPkgs = pkgs.filter { it.isUserInstalled }
    val totalSize = calculateDirSize(fileManager.globalSitePackagesDir)
    val cacheSize = calculateDirSize(fileManager.wheelCacheDir)
    val blocked = readBlockedPackages()
    val sysPathStr = runCatching {
      val arr = JSONArray(engine.getSysPathsJson(fileManager.globalSitePackagesDir))
      (0 until arr.length()).joinToString("\n") { arr.getString(it) }
    }.getOrElse { fileManager.globalSitePackagesDir.absolutePath }

    val nativeCatalog = getNativeRepoCatalog()
    PythonEnvironmentInfo(
      pythonVersion = pyVer,
      androidApiLevel = Build.VERSION.SDK_INT,
      primaryAbi = primaryAbi(),
      supportedAbis = supportedAbis(),
      sitePackagesPath = fileManager.globalSitePackagesDir.absolutePath,
      wheelCachePath = fileManager.wheelCacheDir.absolutePath,
      pythonPath = sysPathStr,
      totalPackagesCount = pkgs.size,
      centralPackagesCount = centralPkgs.size,
      bundledPackagesCount = pkgs.count { it.isBundledCore },
      nativePackagesCount = centralPkgs.count { it.isNative },
      nativeCatalogCount = nativeCatalog.count { !it.requiresNdkBuild && it.isAvailableForDevice },
      totalSizeBytes = totalSize,
      cacheSizeBytes = cacheSize,
      updatesAvailableCount = centralPkgs.count { it.hasUpdate },
      incompatibleCount = blocked.size,
      conflicts = conflicts,
      isHealthy = conflicts.isEmpty() && centralPkgs.none { it.isCorrupted }
    )
  }

  fun getNativeRepoCatalog(): List<NativeRepoCatalogItem> =
    nativeRepository?.listCatalog(supportedAbis(), Build.VERSION.SDK_INT).orEmpty()

  fun listRepositories(): List<CustomPackageRepository> = repoClient.listRepositories()

  fun addCustomRepository(
    name: String,
    url: String,
    type: PackageRepoType? = null
  ): CustomPackageRepository = repoClient.addCustomRepository(name, url, type)

  fun toggleRepository(repoId: String, enabled: Boolean) = repoClient.toggleRepository(repoId, enabled)

  fun removeRepository(repoId: String) = repoClient.removeRepository(repoId)

  fun parsePackageTarget(raw: String): ParsedPackageTarget? = repoClient.parsePackageTarget(raw)

  suspend fun searchPyPi(
    query: String,
    indexUrl: String? = null,
    extraIndexUrls: List<String> = emptyList()
  ): PackageCompatibilityReport = withContext(Dispatchers.IO) {
    val target = repoClient.parsePackageTarget(query)
      ?: return@withContext PackageCompatibilityReport(
        packageName = query.trim(),
        requestedVersion = null,
        latestVersion = null,
        summary = "",
        status = CompatibilityStatus.NOT_FOUND,
        reason = "اسم أو رابط المكتبة غير صالح."
      )
    if (target.directUrl != null) {
      return@withContext repoClient.resolveDirectUrlTarget(target)
    }
    if (target.localFile != null) {
      return@withContext if (target.localFile.exists()) {
        PackageCompatibilityReport(
          packageName = target.packageName,
          requestedVersion = null,
          latestVersion = "local",
          summary = "حزمة محلية (${target.localFile.name})",
          status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
          pureWheelFilename = target.localFile.name,
          sourceRepo = "ملف محلي",
          isSourceArchive = !target.localFile.name.endsWith(".whl", ignoreCase = true)
        )
      } else {
        PackageCompatibilityReport(
          packageName = target.packageName,
          requestedVersion = null,
          latestVersion = null,
          summary = "",
          status = CompatibilityStatus.NOT_FOUND,
          reason = "الملف المحلي غير موجود: ${target.localFile.absolutePath}"
        )
      }
    }
    inspectCompatibilityInternal(target.packageName, target.requestedVersion, indexUrl, extraIndexUrls)
  }

  suspend fun inspectCompatibility(rawSpec: String): PackageCompatibilityReport =
    searchPyPi(rawSpec)

  suspend fun installLocalArchive(
    inputStream: InputStream,
    filename: String,
    onProgress: (String, Float) -> Unit = { _, _ -> }
  ): PackageInstallResult = withContext(Dispatchers.IO) {
    val safeName = filename.substringAfterLast('/').ifBlank { "local_package.whl" }
    val cachedFile = File(fileManager.wheelCacheDir, safeName)
    runCatching {
      inputStream.use { src ->
        cachedFile.outputStream().use { dst -> src.copyTo(dst) }
      }
    }.onFailure { err ->
      return@withContext PackageInstallResult.Failure(safeName, "تعذر قراءة الملف المحلي: ${err.message}")
    }
    installPackage(cachedFile.absolutePath, upgrade = true, onProgress = onProgress)
  }

  suspend fun installPackage(
    rawSpec: String,
    upgrade: Boolean = false,
    noDeps: Boolean = false,
    forceReinstall: Boolean = false,
    indexUrl: String? = null,
    extraIndexUrls: List<String> = emptyList(),
    onProgress: (String, Float) -> Unit = { _, _ -> }
  ): PackageInstallResult = withContext(Dispatchers.IO) {
    if (envMutex.isLocked) {
      return@withContext PackageInstallResult.Failure(
        rawSpec,
        "توجد عملية إدارة مكتبات جارية حالياً. تم منع التثبيت المتزامن لحماية البيئة."
      )
    }

    envMutex.withLock {
      val target = repoClient.parsePackageTarget(rawSpec)
        ?: return@withLock PackageInstallResult.Failure(rawSpec, "صيغة اسم أو رابط المكتبة غير صالحة.")
      val pkgName = target.packageName
      val requestedVersion = target.requestedVersion
      val norm = normalizeName(pkgName)

      if ((upgrade || forceReinstall) && runningBotsCountProvider() > 0) {
        return@withLock PackageInstallResult.Failure(
          pkgName,
          "لا يمكن تحديث أو إعادة تثبيت المكتبة أثناء تشغيل روبوت نشط. أوقف الروبوتات أولاً لحماية البيئة."
        )
      }

      if (target.localFile != null) {
        if (!target.localFile.exists()) {
          return@withLock PackageInstallResult.Failure(pkgName, "الملف غير موجود: ${target.localFile.absolutePath}")
        }
        onProgress("تثبيت الحزمة المحلية ${target.localFile.name}...", 0.4f)
        val visited = mutableSetOf<String>()
        val installedChain = mutableListOf<String>()
        val res = installFromArchiveFile(
          pkgName = pkgName,
          archiveFile = target.localFile,
          sourceRepo = "ملف محلي",
          summaryHint = "حزمة محلية (${target.localFile.name})",
          noDeps = noDeps,
          visited = visited,
          installedChain = installedChain,
          depth = 0,
          indexUrl = indexUrl,
          extraIndexUrls = extraIndexUrls,
          onProgress = onProgress
        )
        if (res is PackageInstallResult.Success) {
          latestCache[normalizeName(res.packageName)] = res.version
          saveEnvironmentBackup()
          appendAudit("INSTALL_LOCAL", res.packageName, res.version, true, res.details)
        }
        onProgress("اكتملت العملية.", 1.0f)
        return@withLock res
      }

      onProgress("جارٍ البحث عن $pkgName عبر المستودعات المتاحة...", 0.12f)
      val report = if (target.directUrl != null) {
        repoClient.resolveDirectUrlTarget(target)
      } else {
        inspectCompatibilityInternal(pkgName, requestedVersion, indexUrl, extraIndexUrls)
      }

      if (report.status == CompatibilityStatus.ALREADY_INSTALLED && !upgrade && !forceReinstall && requestedVersion == null) {
        onProgress("المكتبة مثبتة مسبقاً.", 1.0f)
        return@withLock PackageInstallResult.Success(
          packageName = report.packageName,
          version = report.latestVersion ?: "",
          details = "المكتبة ${report.packageName} مثبتة وجاهزة بالفعل في البيئة المركزية."
        )
      }

      if (report.status != CompatibilityStatus.PURE_PYTHON_COMPATIBLE &&
        report.status != CompatibilityStatus.ANDROID_NATIVE_REPO &&
        report.status != CompatibilityStatus.ALREADY_INSTALLED
      ) {
        recordBlockedPackage(report.packageName, report.reason)
        appendAudit(
          action = "BLOCKED",
          packageName = report.packageName,
          version = report.latestVersion ?: "-",
          success = false,
          message = report.reason
        )
        return@withLock when (report.status) {
          CompatibilityStatus.BUILD_REQUIRED_NDK,
          CompatibilityStatus.CHAQUOPY_BUILD_TIME_NATIVE,
          CompatibilityStatus.INCOMPATIBLE_NATIVE_OR_OS,
          CompatibilityStatus.PYTHON_VERSION_MISMATCH -> PackageInstallResult.AndroidLimitation(
            packageName = report.packageName,
            reason = report.reason,
            alternative = report.alternative
          )
          else -> PackageInstallResult.Failure(report.packageName, report.reason)
        }
      }

      saveEnvironmentBackup()
      val visited = mutableSetOf<String>()
      val installedChain = mutableListOf<String>()
      val res = installRecursive(
        pkgName = report.packageName,
        requestedVersion = requestedVersion,
        upgrade = upgrade,
        noDeps = noDeps,
        forceReinstall = forceReinstall,
        depth = 0,
        visited = visited,
        installedChain = installedChain,
        preResolvedReport = report,
        indexUrl = indexUrl,
        extraIndexUrls = extraIndexUrls,
        onProgress = onProgress
      )

      when (res) {
        is PackageInstallResult.Success -> {
          latestCache[normalizeName(res.packageName)] = res.version
          latestCache[norm] = res.version
          saveEnvironmentBackup()
          val actionTag = when {
            upgrade -> "UPDATE"
            report.status == CompatibilityStatus.ANDROID_NATIVE_REPO -> "INSTALL_NATIVE"
            report.sourceRepo != "PyPI" && report.sourceRepo != "PyPI الرسمي" -> "INSTALL_REPO"
            else -> "INSTALL"
          }
          appendAudit(
            action = actionTag,
            packageName = res.packageName,
            version = res.version,
            success = true,
            message = res.details
          )
        }
        is PackageInstallResult.AndroidLimitation -> {
          recordBlockedPackage(res.packageName, res.reason)
          appendAudit("BLOCKED", res.packageName, "-", false, res.reason)
        }
        is PackageInstallResult.Failure -> {
          appendAudit("ERROR", res.packageName, "-", false, res.error)
        }
      }
      onProgress("اكتملت العملية.", 1.0f)
      res
    }
  }

  suspend fun updatePackage(
    packageName: String,
    onProgress: (String, Float) -> Unit = { _, _ -> }
  ): PackageInstallResult = installPackage(packageName, upgrade = true, onProgress = onProgress)

  suspend fun checkForUpdates(): Map<String, String> = withContext(Dispatchers.IO) {
    val reg = readJsonObject(registryFile)
    val updates = mutableMapOf<String, String>()
    for (key in reg.keys()) {
      val obj = reg.optJSONObject(key) ?: continue
      val name = obj.optString("name", key)
      val currentVer = obj.optString("version", "0.0.0")
      val report = inspectCompatibilityInternal(name, null)
      val latest = report.latestVersion
      if (!latest.isNullOrBlank()) {
        latestCache[normalizeName(name)] = latest
        if (compareVersions(latest, currentVer) > 0) {
          updates[name] = latest
        }
      }
    }
    updates
  }

  suspend fun repairPackage(packageName: String): PackageInstallResult = withContext(Dispatchers.IO) {
    if (envMutex.isLocked) {
      return@withContext PackageInstallResult.Failure(packageName, "توجد عملية أخرى قيد التنفيذ.")
    }
    envMutex.withLock {
      val norm = normalizeName(packageName)
      val reg = readJsonObject(registryFile)
      val entry = reg.optJSONObject(norm)
        ?: return@withLock PackageInstallResult.Failure(packageName, "المكتبة غير مسجلة في المستودع المركزي.")
      val wheelName = entry.optString("wheel")
      val cachedWheel = if (wheelName.isNotBlank()) File(fileManager.wheelCacheDir, wheelName) else null

      if (cachedWheel != null && cachedWheel.exists()) {
        if (!cachedWheel.name.endsWith(".whl", ignoreCase = true)) {
          val repaired = installFromArchiveFile(
            pkgName = entry.optString("name", packageName),
            archiveFile = cachedWheel,
            sourceRepo = entry.optString("sourceRepo", "الكاش المحلي"),
            summaryHint = entry.optString("summary", ""),
            visited = mutableSetOf(),
            installedChain = mutableListOf(),
            depth = 0,
            indexUrl = null,
            extraIndexUrls = emptyList(),
            onProgress = { _, _ -> }
          )
          if (repaired is PackageInstallResult.Success) {
            appendAudit("REPAIR", repaired.packageName, repaired.version, true, "تم إصلاح المكتبة من الأرشيف المحلي ($wheelName)")
          }
          return@withLock repaired
        }
        val extracted = extractWheelToGlobalSitePackages(cachedWheel)
        val size = extracted.sumOf { File(fileManager.globalSitePackagesDir, it).length() }
        entry.put("files", JSONArray(extracted))
        entry.put("sizeBytes", size)
        reg.put(norm, entry)
        writeJsonObject(registryFile, reg)
        val ver = entry.optString("version", "")
        appendAudit("REPAIR", packageName, ver, true, "تم إصلاح المكتبة من المستودع المحلي ($wheelName)")
        return@withLock PackageInstallResult.Success(
          packageName = entry.optString("name", packageName),
          version = ver,
          details = "تمت إعادة تثبيت وإصلاح $wheelName بنجاح من المستودع المحلي."
        )
      }
      // Fallback: re-download from PyPI
      val ver = entry.optString("version").takeIf { it.isNotBlank() }
      val spec = if (ver != null) "$packageName==$ver" else packageName
      val report = inspectCompatibilityInternal(packageName, ver)
      if (report.pureWheelUrl == null && report.nativeAssetPath == null) {
        return@withLock PackageInstallResult.Failure(packageName, "تعذر العثور على ملف Wheel لإصلاح المكتبة.")
      }
      val res = installRecursive(
        pkgName = packageName,
        requestedVersion = ver,
        upgrade = true,
        forceReinstall = true,
        depth = 0,
        visited = mutableSetOf(),
        installedChain = mutableListOf(),
        preResolvedReport = report
      ) { _, _ -> }
      if (res is PackageInstallResult.Success) {
        appendAudit("REPAIR", res.packageName, res.version, true, "تم إصلاح المكتبة وإعادة تحميلها من PyPI")
      }
      res
    }
  }

  suspend fun uninstallPackage(
    packageName: String,
    force: Boolean = false
  ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    if (envMutex.isLocked) {
      return@withContext false to "توجد عملية إدارة مكتبات جارية حالياً."
    }
    envMutex.withLock {
      if (runningBotsCountProvider() > 0) {
        return@withContext false to "لا يمكن حذف '$packageName' أثناء تشغيل روبوت نشط. أوقف الروبوتات أولاً."
      }

      val norm = normalizeName(packageName)
      val reg = readJsonObject(registryFile)
      val entry = reg.optJSONObject(norm)
      if (entry == null) {
        val bundled = listInstalledPackages().firstOrNull { normalizeName(it.name) == norm && it.isBundledCore }
        return@withContext if (bundled != null) {
          false to "المكتبة '${bundled.name}' مدمجة في نواة التطبيق (Chaquopy) ولا يمكن حذفها."
        } else {
          false to "المكتبة '$packageName' غير مثبتة في البيئة المركزية."
        }
      }

      // Check reverse dependencies unless forced
      if (!force) {
        val dependents = findReverseDependents(norm, reg)
        if (dependents.isNotEmpty()) {
          return@withContext false to "المكتبة مطلوبة بواسطة: ${dependents.joinToString("، ")}. احذفها أولاً أو فعّل الحذف القسري."
        }
      }

      val removedCount = removeTrackedFiles(entry)
      val ver = entry.optString("version", "")
      val displayName = entry.optString("name", packageName)
      reg.remove(norm)
      writeJsonObject(registryFile, reg)
      appendAudit("UNINSTALL", displayName, ver, true, "تم حذف $displayName ($removedCount ملف) من البيئة المركزية")
      true to "تم حذف '$displayName' ($ver) من البيئة المشتركة بنجاح."
    }
  }

  suspend fun resetGlobalEnvironment(): String = withContext(Dispatchers.IO) {
    if (envMutex.isLocked) return@withContext "توجد عملية جارية حالياً."
    if (runningBotsCountProvider() > 0) {
      return@withContext "أوقف جميع الروبوتات النشطة قبل إعادة تهيئة البيئة."
    }
    envMutex.withLock {
      fileManager.globalSitePackagesDir.deleteRecursively()
      fileManager.globalSitePackagesDir.mkdirs()
      latestCache.clear()
      appendAudit("RESET", "global_site_packages", "-", true, "تمت إعادة تهيئة بيئة المكتبات المركزية بالكامل")
      "تمت إعادة تهيئة البيئة المركزية وتنظيفها بنجاح."
    }
  }

  suspend fun clearWheelCache(): Long = withContext(Dispatchers.IO) {
    val freed = calculateDirSize(fileManager.wheelCacheDir)
    fileManager.wheelCacheDir.deleteRecursively()
    fileManager.wheelCacheDir.mkdirs()
    freed
  }

  suspend fun installRequirementsTxt(
    content: String,
    indexUrl: String? = null,
    extraIndexUrls: List<String> = emptyList(),
    onProgress: (String, Float) -> Unit = { _, _ -> }
  ): List<PackageInstallResult> = withContext(Dispatchers.IO) {
    var resolvedIndex = indexUrl
    val resolvedExtras = extraIndexUrls.toMutableList()
    val specs = linkedSetOf<String>()

    // 1. Automatically extract third-party imports if the user pasted or imported Python code
    val extractedImports = BotDependencyResolver.extractThirdPartyImportsFromCode(content)
    extractedImports.forEach { (_, pkgName) -> specs.add(pkgName) }

    val looksLikePythonCode = extractedImports.isNotEmpty() || content.lines().any { l ->
      val t = l.trim()
      t.startsWith("import ") || t.startsWith("from ") || t.startsWith("def ") ||
        t.startsWith("class ") || t.startsWith("async def ")
    }

    // 2. Parse standard requirements.txt lines & pip install lines
    val pythonCodePrefixes = listOf(
      "import ", "from ", "def ", "class ", "async ", "await ", "if ", "elif ", "else:",
      "for ", "while ", "try:", "except", "finally:", "with ", "return ", "return",
      "raise ", "pass", "break", "continue", "print(", "@", "\"\"\"", "'''"
    )
    for (rawLine in content.lines()) {
      val line = rawLine.substringBefore('#').trim()
      if (line.isBlank()) continue
      if (rawLine.firstOrNull()?.isWhitespace() == true && looksLikePythonCode) continue
      when {
        line.startsWith("--index-url ") || line.startsWith("-i ") -> {
          val u = line.substringAfter(' ').trim()
          if (u.startsWith("http")) resolvedIndex = u
        }
        line.startsWith("--extra-index-url ") || line.startsWith("--find-links ") || line.startsWith("-f ") -> {
          val u = line.substringAfter(' ').trim()
          if (u.startsWith("http")) resolvedExtras.add(u)
        }
        line.startsWith("-") -> Unit
        Regex("""^(?:python3?\s+-m\s+)?pip3?\s+install\s+""", RegexOption.IGNORE_CASE).containsMatchIn(line) -> {
          val tokens = line.replace(Regex("""^(?:python3?\s+-m\s+)?pip3?\s+install\s+""", RegexOption.IGNORE_CASE), "")
            .split(Regex("\\s+")).filter { it.isNotBlank() }
          var i = 0
          while (i < tokens.size) {
            val tok = tokens[i]
            when {
              tok == "-i" || tok == "--index-url" -> if (i + 1 < tokens.size) { resolvedIndex = tokens[++i] }
              tok == "--extra-index-url" || tok == "-f" || tok == "--find-links" -> if (i + 1 < tokens.size) { resolvedExtras.add(tokens[++i]) }
              tok.startsWith("-") -> Unit
              else -> repoClient.parsePackageTarget(tok)?.let { specs.add(tok) }
            }
            i++
          }
        }
        pythonCodePrefixes.any { line.startsWith(it) } -> Unit
        looksLikePythonCode && (line.contains('(') || line.contains(" = ")) -> Unit
        else -> {
          val parsed = repoClient.parsePackageTarget(line)
          if (parsed != null) specs.add(line)
        }
      }
    }

    if (specs.isEmpty()) {
      return@withContext if (looksLikePythonCode) {
        listOf(
          PackageInstallResult.Success(
            packageName = "Python Stdlib",
            version = "3.11",
            details = "جميع المكتبات المستوردة في الكود مدمجة في نواة Python القياسية ولا تحتاج تثبيتاً إضافياً."
          )
        )
      } else {
        listOf(
          PackageInstallResult.Failure("requirements.txt", "الملف فارغ أو لا يحتوي على مكتبات صالحة.")
        )
      }
    }
    val specList = specs.toList()
    val results = mutableListOf<PackageInstallResult>()
    specList.forEachIndexed { idx, spec ->
      onProgress("تثبيت ${idx + 1}/${specList.size}: $spec", idx.toFloat() / specList.size.coerceAtLeast(1))
      results.add(
        installPackage(
          rawSpec = spec,
          upgrade = false,
          indexUrl = resolvedIndex,
          extraIndexUrls = resolvedExtras,
          onProgress = { _, _ -> }
        )
      )
    }
    results
  }

  suspend fun getPackageDetails(packageName: String): PythonPackageInfo? =
    listInstalledPackages().firstOrNull { normalizeName(it.name) == normalizeName(packageName) }

  suspend fun getAuditLogs(): List<PackageAuditEntry> = withContext(Dispatchers.IO) {
    val arr = readJsonArray(auditFile)
    (0 until arr.length()).mapNotNull { idx ->
      val o = arr.optJSONObject(idx) ?: return@mapNotNull null
      PackageAuditEntry(
        id = o.optString("id"),
        timestamp = o.optLong("timestamp"),
        action = o.optString("action"),
        packageName = o.optString("packageName"),
        version = o.optString("version"),
        success = o.optBoolean("success"),
        message = o.optString("message")
      )
    }
  }

  suspend fun verifyPackageImport(
    packageName: String,
    customCode: String? = null
  ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    val norm = normalizeName(packageName)
    val repoEntry = nativeRepository?.findPackage(packageName)
    val moduleGuess = when (norm) {
      "pillow" -> "PIL"
      "beautifulsoup4" -> "bs4"
      "pyyaml" -> "yaml"
      "python-dateutil" -> "dateutil"
      "python-dotenv" -> "dotenv"
      "pyjwt" -> "jwt"
      "pytelegrambotapi" -> "telebot"
      "python-telegram-bot" -> "telegram"
      "arabic-reshaper" -> "arabic_reshaper"
      "scikit-learn" -> "sklearn"
      "opencv-python" -> "cv2"
      "fonttools" -> "fontTools"
      else -> norm.replace('-', '_')
    }
    val snippet = customCode?.takeIf { it.isNotBlank() }
      ?: repoEntry?.importCheck?.takeIf { it.isNotBlank() }
      ?: "import $moduleGuess; print('IMPORT_OK', getattr($moduleGuess, '__version__', 'ok'))"
    val out = StringBuilder()
    val err = StringBuilder()
    val exit = runCatching {
      engine.executeSnippet(
        code = snippet,
        extraPackagesDir = fileManager.globalSitePackagesDir,
        callback = object : BotOutputCallback {
          override fun onStdout(text: String) { out.append(text) }
          override fun onStderr(text: String) { err.append(text) }
        }
      )
    }.getOrElse {
      err.append(it.message ?: "Execution failed")
      1
    }
    if (exit == 0) {
      true to out.toString().trim().ifBlank { "IMPORT_OK ($packageName)" }
    } else {
      false to (err.toString().trim().ifBlank { out.toString().trim() }.ifBlank { "Import failed (exit $exit)" })
    }
  }

  private fun isRobolectricRuntime(): Boolean =
    Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
      Build.MODEL.equals("robolectric", ignoreCase = true)

  suspend fun getBlockedAttempts(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
    readBlockedPackages()
  }

  private fun inspectCompatibilityInternal(
    pkgName: String,
    requestedVersion: String?,
    indexUrl: String? = null,
    extraIndexUrls: List<String> = emptyList()
  ): PackageCompatibilityReport {
    val norm = normalizeName(pkgName)
    val reg = readJsonObject(registryFile)
    val localEntry = reg.optJSONObject(norm)

    // 1. Check APK-bundled Android Native Package Repository (Python 3.11 + ABI + SHA-256 verified)
    val repoEntry = nativeRepository?.findPackage(pkgName)
    if (repoEntry != null && (requestedVersion == null || requestedVersion == repoEntry.version)) {
      val artifact = nativeRepository.resolveArtifactForDevice(repoEntry, supportedAbis(), Build.VERSION.SDK_INT)
      if (artifact == null) {
        val repoAbis = repoEntry.artifacts.keys.filter { it != "any" }.joinToString(", ")
        return PackageCompatibilityReport(
          packageName = repoEntry.name,
          requestedVersion = requestedVersion,
          latestVersion = repoEntry.version,
          summary = repoEntry.summary,
          requiresPython = "==3.11.*",
          status = CompatibilityStatus.INCOMPATIBLE_NATIVE_OR_OS,
          minApiLevel = repoEntry.minApi,
          sourceRepo = "Android Native Repo",
          dependencies = repoEntry.dependencies,
          reason = "معمارية الهاتف (${primaryAbi()}) أو API (${Build.VERSION.SDK_INT}) غير مغطاة في المستودع المحلي المجهز لـ (${repoAbis} | API ${repoEntry.minApi}+).",
          alternative = "أعد توليد المستودع عبر: python3 native_repo_builder/build_native_repo.py --abis ${primaryAbi()}"
        )
      }
      if (localEntry != null && localEntry.optString("version") == repoEntry.version) {
        return PackageCompatibilityReport(
          packageName = repoEntry.name,
          requestedVersion = requestedVersion,
          latestVersion = repoEntry.version,
          summary = repoEntry.summary,
          requiresPython = "==3.11.*",
          status = CompatibilityStatus.ALREADY_INSTALLED,
          pureWheelFilename = artifact.filename,
          nativeAssetPath = artifact.assetPath,
          expectedSha256 = artifact.sha256,
          expectedAbi = artifact.abi,
          minApiLevel = repoEntry.minApi,
          importCheck = repoEntry.importCheck,
          sourceRepo = "Android Native Repo",
          dependencies = repoEntry.dependencies
        )
      }
      return PackageCompatibilityReport(
        packageName = repoEntry.name,
        requestedVersion = requestedVersion,
        latestVersion = repoEntry.version,
        summary = repoEntry.summary,
        requiresPython = "==3.11.*",
        status = CompatibilityStatus.ANDROID_NATIVE_REPO,
        pureWheelFilename = artifact.filename,
        nativeAssetPath = artifact.assetPath,
        expectedSha256 = artifact.sha256,
        expectedAbi = artifact.abi,
        minApiLevel = repoEntry.minApi,
        importCheck = repoEntry.importCheck,
        sourceRepo = "Android Native Repo",
        dependencies = repoEntry.dependencies
      )
    }

    val unavailNotice = nativeRepository?.findUnavailableNotice(pkgName)
    if (unavailNotice != null) {
      return PackageCompatibilityReport(
        packageName = unavailNotice.displayName,
        requestedVersion = requestedVersion,
        latestVersion = unavailNotice.latestKnownChaquopy,
        summary = "مكتبة أصلية تتطلب بناءً مسبقاً بـ Android NDK",
        requiresPython = "==3.11.*",
        status = CompatibilityStatus.BUILD_REQUIRED_NDK,
        sourceRepo = "Android Native Repo",
        reason = unavailNotice.reason,
        alternative = unavailNotice.alternative
      )
    }

    // 2. Build ordered repository query chain: explicit --index-url -> extraIndexUrls -> configured/built-in repositories
    val configuredRepos = repoClient.listRepositories().filter { it.enabled }
    val searchPlan = buildList {
      if (!indexUrl.isNullOrBlank()) {
        add(
          CustomPackageRepository(
            id = "cli_index",
            name = "مستودع مخصص",
            url = indexUrl.trimEnd('/'),
            type = repoClient.inferRepoType(indexUrl),
            enabled = true
          )
        )
      }
      extraIndexUrls.filter { it.isNotBlank() }.forEachIndexed { idx, extra ->
        add(
          CustomPackageRepository(
            id = "cli_extra_$idx",
            name = "مستودع إضافي",
            url = extra.trimEnd('/'),
            type = repoClient.inferRepoType(extra),
            enabled = true
          )
        )
      }
      if (indexUrl.isNullOrBlank()) {
        addAll(configuredRepos)
      }
    }

    var bestDiagnostic: PackageCompatibilityReport? = null
    val searchedNames = mutableListOf<String>()
    var networkErrorCount = 0

    for (repo in searchPlan) {
      searchedNames.add(repo.name)
      val candidate: PackageCompatibilityReport? = when (repo.type) {
        PackageRepoType.PYPI_JSON -> {
          val r = queryPypiJsonRepo(repo.name, repo.url, pkgName, requestedVersion, localEntry)
          when (r.status) {
            CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
            CompatibilityStatus.ALREADY_INSTALLED -> r
            CompatibilityStatus.NETWORK_ERROR -> {
              networkErrorCount++
              null
            }
            CompatibilityStatus.NOT_FOUND -> null
            else -> {
              if (bestDiagnostic == null) bestDiagnostic = r
              null
            }
          }
        }
        PackageRepoType.SIMPLE_INDEX -> {
          val r = repoClient.querySimpleIndex(repo.name, repo.url, pkgName, requestedVersion, primaryAbi())
          when (r?.status) {
            CompatibilityStatus.PURE_PYTHON_COMPATIBLE -> {
              if (localEntry != null && r.latestVersion != null && localEntry.optString("version") == r.latestVersion) {
                r.copy(status = CompatibilityStatus.ALREADY_INSTALLED)
              } else r
            }
            CompatibilityStatus.INCOMPATIBLE_NATIVE_OR_OS -> {
              if (bestDiagnostic == null) bestDiagnostic = r
              null
            }
            else -> null
          }
        }
        PackageRepoType.CHAQUOPY -> {
          val (pureUrl, nativeWheel) = repoClient.queryChaquopyPureOrNative(pkgName, primaryAbi())
          when {
            pureUrl != null -> PackageCompatibilityReport(
              packageName = pkgName,
              requestedVersion = requestedVersion,
              latestVersion = requestedVersion ?: "chaquopy",
              summary = "حزمة Pure-Python من مستودع Chaquopy",
              status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
              pureWheelUrl = pureUrl,
              pureWheelFilename = pureUrl.substringAfterLast('/'),
              sourceRepo = repo.name
            )
            nativeWheel != null -> {
              if (bestDiagnostic == null) {
                bestDiagnostic = PackageCompatibilityReport(
                  packageName = pkgName,
                  requestedVersion = requestedVersion,
                  latestVersion = "cp311",
                  summary = "حزمة أصلية في Chaquopy",
                  status = CompatibilityStatus.CHAQUOPY_BUILD_TIME_NATIVE,
                  chaquopyWheelMatch = nativeWheel,
                  sourceRepo = repo.name,
                  reason = "تتوفر كحزمة ثنائية أصلية لـ Chaquopy ($nativeWheel) وتتطلب إدماجها وقت البناء في app/build.gradle.kts.",
                  alternative = "أضف install(\"${pkgName.lowercase()}\") في chaquopy { pip { ... } } وأعد بناء APK."
                )
              }
              null
            }
            else -> null
          }
        }
        PackageRepoType.GITHUB_SEARCH -> {
          if (requestedVersion == null) {
            repoClient.searchGitHubPythonPackage(pkgName)
          } else null
        }
      }

      if (candidate != null) {
        return candidate
      }
    }

    if (bestDiagnostic != null) return bestDiagnostic

    return if (networkErrorCount > 0 && networkErrorCount == searchPlan.size) {
      PackageCompatibilityReport(
        packageName = pkgName,
        requestedVersion = requestedVersion,
        latestVersion = null,
        summary = "",
        status = CompatibilityStatus.NETWORK_ERROR,
        reason = "تعذر الاتصال بالمستودعات (${searchedNames.distinct().joinToString("، ")}). تحقق من اتصال الإنترنت."
      )
    } else {
      PackageCompatibilityReport(
        packageName = pkgName,
        requestedVersion = requestedVersion,
        latestVersion = null,
        summary = "",
        status = CompatibilityStatus.NOT_FOUND,
        reason = "لم يتم العثور على '$pkgName' في أي مستودع (${searchedNames.distinct().joinToString("، ")}). يمكنك لصق رابط GitHub أو رابط .whl مباشرة أو إضافة مستودع مخصص."
      )
    }
  }

  private fun queryPypiJsonRepo(
    repoName: String,
    baseUrl: String,
    pkgName: String,
    requestedVersion: String?,
    localEntry: JSONObject?
  ): PackageCompatibilityReport {
    val cleanBase = baseUrl.trimEnd('/')
    val url = if (requestedVersion != null) {
      "$cleanBase/$pkgName/$requestedVersion/json"
    } else {
      "$cleanBase/$pkgName/json"
    }

    val jsonText = try {
      val req = Request.Builder().url(url).header("User-Agent", "BotFactory-Android/2.0").build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
          return if (resp.code == 404) {
            PackageCompatibilityReport(
              packageName = pkgName,
              requestedVersion = requestedVersion,
              latestVersion = null,
              summary = "",
              status = CompatibilityStatus.NOT_FOUND,
              sourceRepo = repoName,
              reason = "غير موجود في $repoName (HTTP 404)."
            )
          } else {
            PackageCompatibilityReport(
              packageName = pkgName,
              requestedVersion = requestedVersion,
              latestVersion = null,
              summary = "",
              status = CompatibilityStatus.NETWORK_ERROR,
              sourceRepo = repoName,
              reason = "تعذر الاتصال بـ $repoName (HTTP ${resp.code})."
            )
          }
        }
        resp.body?.string() ?: ""
      }
    } catch (e: Exception) {
      return PackageCompatibilityReport(
        packageName = pkgName,
        requestedVersion = requestedVersion,
        latestVersion = null,
        summary = "",
        status = CompatibilityStatus.NETWORK_ERROR,
        sourceRepo = repoName,
        reason = "خطأ شبكة مع $repoName: ${e.message ?: "غير معروف"}"
      )
    }

    val root = runCatching { JSONObject(jsonText) }.getOrNull()
      ?: return PackageCompatibilityReport(
        packageName = pkgName,
        requestedVersion = requestedVersion,
        latestVersion = null,
        summary = "",
        status = CompatibilityStatus.NETWORK_ERROR,
        sourceRepo = repoName,
        reason = "استجابة JSON غير صالحة من $repoName."
      )

    val info = root.optJSONObject("info")
    val canonicalName = info?.optString("name")?.takeIf { it.isNotBlank() } ?: pkgName
    val version = info?.optString("version")?.takeIf { it.isNotBlank() } ?: (requestedVersion ?: "0.0.0")
    val summary = info?.optString("summary") ?: ""
    val author = info?.optString("author") ?: ""
    val license = info?.optString("license")?.take(40) ?: ""
    val requiresPython = info?.optString("requires_python") ?: ""

    val deps = extractUnconditionalDeps(info?.optJSONArray("requires_dist"))

    if (!isPython311Compatible(requiresPython)) {
      return PackageCompatibilityReport(
        packageName = canonicalName,
        requestedVersion = requestedVersion,
        latestVersion = version,
        summary = summary,
        author = author,
        license = license,
        requiresPython = requiresPython,
        status = CompatibilityStatus.PYTHON_VERSION_MISMATCH,
        sourceRepo = repoName,
        reason = "المكتبة تتطلب Python ($requiresPython)، بينما البيئة الحالية تعمل بـ Python 3.11.",
        alternative = "جرب تحديد إصدار أقدم متوافق مع Python 3.11 باستخدام ==version.",
        dependencies = deps
      )
    }

    val urls = root.optJSONArray("urls") ?: JSONArray()
    var pureWheelUrl: String? = null
    var pureWheelFilename: String? = null
    var sdistUrl: String? = null
    var sdistFilename: String? = null
    var hasNativeWheelsOnly = false

    for (i in 0 until urls.length()) {
      val item = urls.getJSONObject(i)
      val ptype = item.optString("packagetype")
      val fname = item.optString("filename")
      if (ptype == "bdist_wheel") {
        if (fname.endsWith("-py3-none-any.whl") || fname.endsWith("-py2.py3-none-any.whl")) {
          pureWheelUrl = item.optString("url")
          pureWheelFilename = fname
          break
        } else {
          hasNativeWheelsOnly = true
        }
      } else if (ptype == "sdist" && sdistUrl == null) {
        if (fname.endsWith(".tar.gz", true) || fname.endsWith(".tgz", true) || fname.endsWith(".zip", true)) {
          sdistUrl = item.optString("url")
          sdistFilename = fname
        }
      }
    }

    if (pureWheelUrl != null && pureWheelFilename != null) {
      val status = if (localEntry != null && localEntry.optString("version") == version) {
        CompatibilityStatus.ALREADY_INSTALLED
      } else {
        CompatibilityStatus.PURE_PYTHON_COMPATIBLE
      }
      return PackageCompatibilityReport(
        packageName = canonicalName,
        requestedVersion = requestedVersion,
        latestVersion = version,
        summary = summary,
        author = author,
        license = license,
        requiresPython = requiresPython,
        status = status,
        pureWheelUrl = pureWheelUrl,
        pureWheelFilename = pureWheelFilename,
        sourceRepo = repoName,
        isSourceArchive = false,
        dependencies = deps
      )
    }

    // Fallback to pure-Python sdist (.tar.gz / .zip) if no native wheels conflict
    if (sdistUrl != null && sdistFilename != null && !hasNativeWheelsOnly && nativeExplanations[normalizeName(canonicalName)] == null) {
      val status = if (localEntry != null && localEntry.optString("version") == version) {
        CompatibilityStatus.ALREADY_INSTALLED
      } else {
        CompatibilityStatus.PURE_PYTHON_COMPATIBLE
      }
      return PackageCompatibilityReport(
        packageName = canonicalName,
        requestedVersion = requestedVersion,
        latestVersion = version,
        summary = summary,
        author = author,
        license = license,
        requiresPython = requiresPython,
        status = status,
        pureWheelUrl = sdistUrl,
        pureWheelFilename = sdistFilename,
        sourceRepo = "$repoName (Source)",
        isSourceArchive = true,
        dependencies = deps
      )
    }

    // Native / non-pure wheel diagnostic
    val (_, chaquopyWheel) = repoClient.queryChaquopyPureOrNative(canonicalName, primaryAbi())
    val known = nativeExplanations[normalizeName(canonicalName)]
    val primaryReason = known?.first ?: if (hasNativeWheelsOnly) {
      "المكتبة تحتوي على إضافات أصلية (C/C++/Rust) ولا توفر حزمة Pure-Python (-none-any.whl) في $repoName."
    } else {
      "المكتبة تتطلب تجميعاً أصلياً غير متاح وقت التشغيل على أندرويد."
    }

    val androidRuntimeNote = "\nبيئة الجهاز: Python 3.11 | ABI: ${primaryAbi()} | Android API ${Build.VERSION.SDK_INT}." +
      " يمنع أندرويد (targetSdk 36 / SELinux) تحميل ملفات .so غير الموقعة من مجلد بيانات التطبيق ديناميكياً."

    val status = if (chaquopyWheel != null) {
      CompatibilityStatus.CHAQUOPY_BUILD_TIME_NATIVE
    } else {
      CompatibilityStatus.INCOMPATIBLE_NATIVE_OR_OS
    }

    val alternative = known?.second ?: if (chaquopyWheel != null) {
      "تتوفر حزمة Chaquopy المتوافقة ($chaquopyWheel). أضف install(\"${canonicalName.lowercase()}\") في chaquopy { pip { ... } } داخل app/build.gradle.kts ثم أعد بناء APK لتضمين الثنائيات في nativeLibraryDir."
    } else {
      "هذه المكتبة لا تملك حزمة متوافقة في مستودع Chaquopy لـ Android ${primaryAbi()}. استخدم مكتبة Pure-Python بديلة أو نفذ المهمة عبر API خارجي."
    }

    return PackageCompatibilityReport(
      packageName = canonicalName,
      requestedVersion = requestedVersion,
      latestVersion = version,
      summary = summary,
      author = author,
      license = license,
      requiresPython = requiresPython,
      status = status,
      chaquopyWheelMatch = chaquopyWheel,
      sourceRepo = repoName,
      reason = primaryReason + androidRuntimeNote,
      alternative = alternative,
      dependencies = deps
    )
  }

  private fun installRecursive(
    pkgName: String,
    requestedVersion: String?,
    upgrade: Boolean,
    noDeps: Boolean = false,
    forceReinstall: Boolean = false,
    depth: Int,
    visited: MutableSet<String>,
    installedChain: MutableList<String>,
    preResolvedReport: PackageCompatibilityReport? = null,
    indexUrl: String? = null,
    extraIndexUrls: List<String> = emptyList(),
    onProgress: (String, Float) -> Unit
  ): PackageInstallResult {
    val norm = normalizeName(pkgName)
    if (!visited.add(norm)) {
      return PackageInstallResult.Success(pkgName, requestedVersion ?: "", "تم التحقق مسبقاً")
    }

    // Check if already in bundled core (e.g., markupsafe)
    val bundled = runCatching {
      val arr = JSONArray(engine.listInstalledPackagesJson(fileManager.globalSitePackagesDir))
      (0 until arr.length())
        .map { arr.getJSONObject(it) }
        .firstOrNull { normalizeName(it.optString("name")) == norm && !it.optBoolean("is_user_installed", false) }
    }.getOrNull()

    if (bundled != null && !upgrade && !forceReinstall && requestedVersion == null && preResolvedReport == null) {
      return PackageInstallResult.Success(
        packageName = bundled.optString("name", pkgName),
        version = bundled.optString("version", ""),
        details = "متوفرة في النواة المدمجة"
      )
    }

    val report = preResolvedReport ?: inspectCompatibilityInternal(pkgName, requestedVersion, indexUrl, extraIndexUrls)
    if (report.status == CompatibilityStatus.ALREADY_INSTALLED && !upgrade && !forceReinstall) {
      return PackageInstallResult.Success(
        packageName = report.packageName,
        version = report.latestVersion ?: "",
        details = "مثبتة بالفعل (${report.latestVersion})"
      )
    }

    val wheelUrl = report.pureWheelUrl
    val nativeAssetPath = report.nativeAssetPath
    val wheelFilename = report.pureWheelFilename
    if ((wheelUrl == null && nativeAssetPath == null) || wheelFilename == null) {
      return when (report.status) {
        CompatibilityStatus.BUILD_REQUIRED_NDK,
        CompatibilityStatus.CHAQUOPY_BUILD_TIME_NATIVE,
        CompatibilityStatus.INCOMPATIBLE_NATIVE_OR_OS,
        CompatibilityStatus.PYTHON_VERSION_MISMATCH -> PackageInstallResult.AndroidLimitation(
          packageName = report.packageName,
          reason = report.reason,
          alternative = report.alternative
        )
        else -> PackageInstallResult.Failure(report.packageName, report.reason)
      }
    }

    val cachedWheelFile = File(fileManager.wheelCacheDir, wheelFilename)
    if (nativeAssetPath != null && nativeRepository != null) {
      onProgress("فحص سلامة SHA-256 لحزمة ${report.packageName} (${report.expectedAbi})...", 0.5f)
      val artifact = NativeRepoArtifact(
        abi = report.expectedAbi ?: primaryAbi(),
        filename = wheelFilename,
        assetPath = nativeAssetPath,
        sha256 = report.expectedSha256 ?: "",
        sizeBytes = 0L,
        fileCount = 0,
        soCount = 0
      )
      val (verifiedOk, verifyMsg) = nativeRepository.copyArtifactToFileAndVerify(artifact, cachedWheelFile)
      if (!verifiedOk) {
        return PackageInstallResult.Failure(report.packageName, verifyMsg)
      }
    } else if (wheelUrl != null) {
      onProgress("تنزيل $wheelFilename من ${report.sourceRepo}...", 0.5f)
      try {
        val req = Request.Builder().url(wheelUrl).header("User-Agent", "BotFactory-Android/2.0").build()
        httpClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) {
            return PackageInstallResult.Failure(report.packageName, "فشل تنزيل الحزمة من ${report.sourceRepo} (HTTP ${resp.code}).")
          }
          val stream = resp.body?.byteStream()
            ?: return PackageInstallResult.Failure(report.packageName, "ملف الحزمة فارغ.")
          cachedWheelFile.outputStream().use { out -> stream.copyTo(out) }
        }
      } catch (e: Exception) {
        cachedWheelFile.delete()
        return PackageInstallResult.Failure(report.packageName, "فشل التنزيل: ${e.message}")
      }
    } else {
      return PackageInstallResult.Failure(report.packageName, "مصدر الحزمة غير متوفر.")
    }

    // If installing a .whl from Simple Index or Direct URL where metadata wasn't pre-populated, inspect wheel METADATA
    val wheelMeta = if (!report.isSourceArchive && wheelFilename.endsWith(".whl", ignoreCase = true)) {
      PackageArchiveInstaller.readWheelMetadata(cachedWheelFile)
    } else {
      ArchivePackageMetadata()
    }

    val mergedDeps = (report.dependencies + wheelMeta.dependencies).distinct()
    val effectiveName = wheelMeta.name?.takeIf { it.isNotBlank() } ?: report.packageName
    val effectiveVersion = wheelMeta.version?.takeIf { it.isNotBlank() } ?: (report.latestVersion ?: "0.0.0")
    val effectiveSummary = report.summary.ifBlank { wheelMeta.summary }

    // Install declared dependencies recursively before extracting if wheel
    if (!noDeps && !report.isSourceArchive && depth < 5) {
      val depRes = installDependencyList(mergedDeps, effectiveName, depth, visited, installedChain, indexUrl, extraIndexUrls, onProgress)
      if (depRes != null) return depRes
    }

    if (report.isSourceArchive) {
      return installFromArchiveFile(
        pkgName = effectiveName,
        archiveFile = cachedWheelFile,
        sourceRepo = report.sourceRepo,
        summaryHint = effectiveSummary,
        noDeps = noDeps,
        visited = visited,
        installedChain = installedChain,
        depth = depth,
        indexUrl = indexUrl,
        extraIndexUrls = extraIndexUrls,
        preDeclaredDeps = mergedDeps,
        versionHint = effectiveVersion,
        onProgress = onProgress
      )
    }

    // Remove previous tracked files if upgrading
    val effectiveNorm = normalizeName(effectiveName)
    val reg = readJsonObject(registryFile)
    val previousEntry = reg.optJSONObject(effectiveNorm) ?: reg.optJSONObject(norm)
    if (previousEntry != null) {
      removeTrackedFiles(previousEntry)
    }

    // Extract safely into globalSitePackagesDir
    onProgress("فك ضغط وتثبيت $effectiveName...", 0.85f)
    val extractedFiles = try {
      extractWheelToGlobalSitePackages(cachedWheelFile)
    } catch (e: Exception) {
      return PackageInstallResult.Failure(effectiveName, "خطأ أثناء تثبيت الحزمة: ${e.message}")
    }

    // Verify ELF ABI header on every extracted .so binary if installed from Native Repo
    val expectedAbi = report.expectedAbi
    if (nativeRepository != null && expectedAbi != null && expectedAbi != "any") {
      val badSo = extractedFiles.firstOrNull { rel ->
        rel.substringAfterLast('/').contains(".so") &&
          !nativeRepository.verifyElfMatchesAbi(File(fileManager.globalSitePackagesDir, rel), expectedAbi)
      }
      if (badSo != null) {
        extractedFiles.forEach { rel -> File(fileManager.globalSitePackagesDir, rel).delete() }
        return PackageInstallResult.AndroidLimitation(
          packageName = effectiveName,
          reason = "تم رصد ملف ثنائي غير مطابق لمعمارية $expectedAbi ($badSo) وتم إيقاف التثبيت لحماية البيئة.",
          alternative = "استخدم حزمة مبنية لـ $expectedAbi من native_repo_builder."
        )
      }
    }

    val installedSize = extractedFiles.sumOf { File(fileManager.globalSitePackagesDir, it).length() }
    val isNativePkg = expectedAbi != null && expectedAbi != "any"
    reg.put(
      effectiveNorm,
      JSONObject().apply {
        put("name", effectiveName)
        put("version", effectiveVersion)
        put("summary", effectiveSummary)
        put("wheel", wheelFilename)
        put("sizeBytes", installedSize)
        put("installedAt", System.currentTimeMillis())
        put("dependencies", JSONArray(mergedDeps))
        put("files", JSONArray(extractedFiles))
        put("isNative", isNativePkg)
        put("sourceRepo", report.sourceRepo)
        if (expectedAbi != null) put("targetAbi", expectedAbi)
        if (!report.expectedSha256.isNullOrBlank()) put("sha256", report.expectedSha256)
      }
    )
    writeJsonObject(registryFile, reg)

    // Live import verification on Android device (skipped for foreign-ABI native binaries under Robolectric host JVM)
    val shouldRunLiveImportCheck = report.importCheck.isNotBlank() &&
      (!isRobolectricRuntime() || !isNativePkg)
    var verifiedNote = ""
    if (shouldRunLiveImportCheck) {
      onProgress("التحقق من استيراد $effectiveName عملياً في Python 3.11...", 0.94f)
      val importErr = StringBuilder()
      val importExit = runCatching {
        engine.executeSnippet(
          code = report.importCheck,
          extraPackagesDir = fileManager.globalSitePackagesDir,
          callback = object : BotOutputCallback {
            override fun onStdout(text: String) {}
            override fun onStderr(text: String) { importErr.append(text) }
          }
        )
      }.getOrElse {
        importErr.append(it.message ?: "error")
        1
      }
      if (importExit != 0) {
        val failedEntry = reg.optJSONObject(effectiveNorm)
        if (failedEntry != null) {
          removeTrackedFiles(failedEntry)
          reg.remove(effectiveNorm)
          writeJsonObject(registryFile, reg)
        }
        return PackageInstallResult.Failure(
          effectiveName,
          "فشل التحقق العملي من استيراد $effectiveName في Python 3.11: ${importErr.toString().trim()}"
        )
      }
      verifiedNote = " (تم اجتياز فحص الاستيراد الفعلي)"
    }

    val depsSummary = if (installedChain.isNotEmpty()) {
      "\nالتبعيات المثبتة/المفحوصة: ${installedChain.distinct().joinToString("، ")}"
    } else ""

    return PackageInstallResult.Success(
      packageName = effectiveName,
      version = effectiveVersion,
      details = if (isNativePkg) {
        "تم تثبيت $effectiveName ($effectiveVersion) الأصلي لمعمارية $expectedAbi مع التحقق من SHA-256 و ELF ABI$verifiedNote.$depsSummary"
      } else {
        "تم تثبيت $effectiveName ($effectiveVersion) من [${report.sourceRepo}] في البيئة المشتركة$verifiedNote.$depsSummary"
      }
    )
  }

  private fun installFromArchiveFile(
    pkgName: String,
    archiveFile: File,
    sourceRepo: String,
    summaryHint: String,
    noDeps: Boolean = false,
    visited: MutableSet<String>,
    installedChain: MutableList<String>,
    depth: Int,
    indexUrl: String?,
    extraIndexUrls: List<String>,
    preDeclaredDeps: List<String> = emptyList(),
    versionHint: String? = null,
    onProgress: (String, Float) -> Unit
  ): PackageInstallResult {
    onProgress("تحليل واستخراج $pkgName من الأرشيف...", 0.7f)
    val isWheel = archiveFile.name.endsWith(".whl", ignoreCase = true)
    if (isWheel) {
      val meta = PackageArchiveInstaller.readWheelMetadata(archiveFile)
      val effectiveName = meta.name?.takeIf { it.isNotBlank() } ?: pkgName
      val effectiveVersion = meta.version?.takeIf { it.isNotBlank() } ?: (versionHint ?: "0.0.0")
      val deps = (preDeclaredDeps + meta.dependencies).distinct()
      if (!noDeps && depth < 5) {
        val depRes = installDependencyList(deps, effectiveName, depth, visited, installedChain, indexUrl, extraIndexUrls, onProgress)
        if (depRes != null) return depRes
      }
      val extracted = try {
        extractWheelToGlobalSitePackages(archiveFile)
      } catch (e: Exception) {
        return PackageInstallResult.Failure(effectiveName, "تعذر فك ملف Wheel: ${e.message}")
      }
      val norm = normalizeName(effectiveName)
      val reg = readJsonObject(registryFile)
      reg.optJSONObject(norm)?.let { removeTrackedFiles(it) }
      val installedSize = extracted.sumOf { File(fileManager.globalSitePackagesDir, it).length() }
      reg.put(
        norm,
        JSONObject().apply {
          put("name", effectiveName)
          put("version", effectiveVersion)
          put("summary", meta.summary.ifBlank { summaryHint })
          put("wheel", archiveFile.name)
          put("sizeBytes", installedSize)
          put("installedAt", System.currentTimeMillis())
          put("dependencies", JSONArray(deps))
          put("files", JSONArray(extracted))
          put("isNative", false)
          put("sourceRepo", sourceRepo)
        }
      )
      writeJsonObject(registryFile, reg)
      return PackageInstallResult.Success(
        packageName = effectiveName,
        version = effectiveVersion,
        details = "تم تثبيت $effectiveName ($effectiveVersion) من [$sourceRepo]."
      )
    }

    val extractRes = PackageArchiveInstaller.extractSourceArchiveToDir(
      archiveFile = archiveFile,
      destRoot = fileManager.globalSitePackagesDir,
      stagingParent = fileManager.wheelCacheDir,
      packageHint = pkgName
    )
    return when (extractRes) {
      is SourceArchiveExtractResult.RequiresNativeCompilation -> PackageInstallResult.AndroidLimitation(
        packageName = extractRes.packageName,
        reason = extractRes.reason,
        alternative = "استخدم حزمة Pure-Python أو أضفها في Chaquopy وقت بناء APK."
      )
      is SourceArchiveExtractResult.Failure -> PackageInstallResult.Failure(pkgName, extractRes.error)
      is SourceArchiveExtractResult.Success -> {
        val allDeps = (preDeclaredDeps + extractRes.dependencies).distinct()
        if (!noDeps && depth < 5 && allDeps.isNotEmpty()) {
          val depRes = installDependencyList(allDeps, extractRes.packageName, depth, visited, installedChain, indexUrl, extraIndexUrls, onProgress)
          if (depRes != null) {
            extractRes.extractedFiles.forEach { File(fileManager.globalSitePackagesDir, it).delete() }
            return depRes
          }
        }
        val norm = normalizeName(extractRes.packageName)
        val reg = readJsonObject(registryFile)
        val finalVer = versionHint?.takeIf { it != "0.0.0" && it != "latest" && it != "direct" } ?: extractRes.version
        val installedSize = extractRes.extractedFiles.sumOf { File(fileManager.globalSitePackagesDir, it).length() }
        reg.put(
          norm,
          JSONObject().apply {
            put("name", extractRes.packageName)
            put("version", finalVer)
            put("summary", extractRes.summary.ifBlank { summaryHint })
            put("wheel", archiveFile.name)
            put("sizeBytes", installedSize)
            put("installedAt", System.currentTimeMillis())
            put("dependencies", JSONArray(allDeps))
            put("files", JSONArray(extractRes.extractedFiles))
            put("isNative", false)
            put("sourceRepo", sourceRepo)
          }
        )
        writeJsonObject(registryFile, reg)
        val depsSummary = if (installedChain.isNotEmpty()) {
          "\nالتبعيات المثبتة: ${installedChain.distinct().joinToString("، ")}"
        } else ""
        PackageInstallResult.Success(
          packageName = extractRes.packageName,
          version = finalVer,
          details = "تم تثبيت ${extractRes.packageName} ($finalVer) من أرشيف المصدر [$sourceRepo].$depsSummary"
        )
      }
    }
  }

  private fun installDependencyList(
    deps: List<String>,
    parentPkg: String,
    depth: Int,
    visited: MutableSet<String>,
    installedChain: MutableList<String>,
    indexUrl: String?,
    extraIndexUrls: List<String>,
    onProgress: (String, Float) -> Unit
  ): PackageInstallResult? {
    for (depSpec in deps) {
      val depTarget = repoClient.parsePackageTarget(depSpec) ?: continue
      val depNorm = normalizeName(depTarget.packageName)
      if (!visited.contains(depNorm)) {
        onProgress("تثبيت تبعية ${depTarget.packageName}...", 0.35f)
        val depResult = installRecursive(
          pkgName = depTarget.packageName,
          requestedVersion = null,
          upgrade = false,
          depth = depth + 1,
          visited = visited,
          installedChain = installedChain,
          indexUrl = indexUrl,
          extraIndexUrls = extraIndexUrls,
          onProgress = onProgress
        )
        when (depResult) {
          is PackageInstallResult.Success -> installedChain.add("${depResult.packageName}==${depResult.version}")
          is PackageInstallResult.AndroidLimitation -> return PackageInstallResult.AndroidLimitation(
            packageName = parentPkg,
            reason = "التبعية المطلوبة '${depResult.packageName}' غير متوافقة: ${depResult.reason}",
            alternative = depResult.alternative
          )
          is PackageInstallResult.Failure -> return PackageInstallResult.Failure(
            packageName = parentPkg,
            error = "تعذر تثبيت التبعية '${depResult.packageName}': ${depResult.error}"
          )
        }
      }
    }
    return null
  }

  private fun saveEnvironmentBackup() {
    runCatching {
      if (registryFile.exists()) {
        registryFile.copyTo(backupRegistryFile, overwrite = true)
      }
    }
  }

  private fun extractWheelToGlobalSitePackages(wheelFile: File): List<String> =
    PackageArchiveInstaller.extractWheelToDir(wheelFile, fileManager.globalSitePackagesDir)

  private fun removeTrackedFiles(entry: JSONObject): Int {
    val files = entry.optJSONArray("files") ?: JSONArray()
    val root = fileManager.globalSitePackagesDir.canonicalFile
    val topDirs = mutableSetOf<String>()
    val affectedDirs = mutableSetOf<File>()
    var removed = 0
    for (i in 0 until files.length()) {
      val rel = files.optString(i)
      if (rel.isNotBlank()) {
        val f = File(root, rel)
        f.parentFile?.let { affectedDirs.add(it) }
        if (f.exists() && f.delete()) removed++
        if ('/' in rel) {
          topDirs.add(rel.substringBefore('/'))
        }
      }
    }
    for (dir in affectedDirs) {
      val pycache = File(dir, "__pycache__")
      if (pycache.exists() && pycache.isDirectory) {
        pycache.listFiles()?.forEach { pyc ->
          if (pyc.isFile) {
            val moduleStem = pyc.name.substringBefore('.')
            val sourcePy = File(dir, "$moduleStem.py")
            if (!sourcePy.exists()) {
              pyc.delete()
            }
          }
        }
        if (pycache.listFiles().isNullOrEmpty()) {
          pycache.delete()
        }
      }
    }
    for (dirName in topDirs) {
      val d = File(root, dirName)
      if (d.exists() && d.isDirectory) {
        pruneEmptyDirs(d)
      }
    }
    return removed
  }

  private fun pruneEmptyDirs(dir: File): Boolean {
    val children = dir.listFiles() ?: return dir.delete()
    for (c in children) {
      if (c.isDirectory) pruneEmptyDirs(c)
    }
    return if (dir.listFiles().isNullOrEmpty()) dir.delete() else false
  }

  private fun checkFilesCorrupted(filesArr: JSONArray): Boolean {
    if (filesArr.length() == 0) return false
    val root = fileManager.globalSitePackagesDir
    var missing = 0
    val sampleLimit = minOf(filesArr.length(), 15)
    for (i in 0 until sampleLimit) {
      val rel = filesArr.optString(i)
      if (rel.isNotBlank() && !File(root, rel).exists()) missing++
    }
    return missing > 0
  }

  private fun findReverseDependents(targetNorm: String, reg: JSONObject): List<String> {
    val dependents = mutableListOf<String>()
    for (key in reg.keys()) {
      if (key == targetNorm) continue
      val obj = reg.optJSONObject(key) ?: continue
      val deps = obj.optJSONArray("dependencies") ?: continue
      for (i in 0 until deps.length()) {
        val depName = parseRequirementSpec(deps.optString(i))?.first ?: continue
        if (normalizeName(depName) == targetNorm) {
          dependents.add(obj.optString("name", key))
          break
        }
      }
    }
    return dependents
  }

  private fun extractUnconditionalDeps(reqDist: JSONArray?): List<String> {
    if (reqDist == null) return emptyList()
    val deps = mutableListOf<String>()
    for (i in 0 until reqDist.length()) {
      val raw = reqDist.optString(i).trim()
      if (raw.isEmpty() || raw.contains(";")) continue
      val name = raw.split(Regex("[<>=!~\\[\\s]"), limit = 2).firstOrNull()?.trim()
      if (!name.isNullOrBlank()) deps.add(name)
    }
    return deps.distinct()
  }

  private fun isPython311Compatible(requiresPython: String): Boolean {
    if (requiresPython.isBlank()) return true
    val parts = requiresPython.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    for (part in parts) {
      val m = Regex("""^(>=|<=|==|!=|>|<)\s*(\d+)\.(\d+)""").find(part) ?: continue
      val op = m.groupValues[1]
      val maj = m.groupValues[2].toIntOrNull() ?: continue
      val min = m.groupValues[3].toIntOrNull() ?: 0
      val target = maj * 100 + min
      val current = 311 // Python 3.11
      val ok = when (op) {
        ">=" -> current >= target
        "<=" -> current <= target
        ">" -> current > target
        "<" -> current < target
        "==" -> current == target
        "!=" -> current != target
        else -> true
      }
      if (!ok) return false
    }
    return true
  }

  fun parseRequirementSpec(raw: String): Pair<String, String?>? =
    repoClient.parsePackageTarget(raw)?.let { it.packageName to it.requestedVersion }

  private fun compareVersions(v1: String, v2: String): Int {
    val p1 = v1.split(Regex("[^0-9]+")).filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }
    val p2 = v2.split(Regex("[^0-9]+")).filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: 0 }
    val max = maxOf(p1.size, p2.size)
    for (i in 0 until max) {
      val a = p1.getOrElse(i) { 0 }
      val b = p2.getOrElse(i) { 0 }
      if (a != b) return a.compareTo(b)
    }
    return 0
  }

  private fun calculateDirSize(dir: File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
  }

  private fun normalizeName(name: String): String =
    name.trim().lowercase().replace(Regex("[-_.]+"), "-")

  private fun appendAudit(
    action: String,
    packageName: String,
    version: String,
    success: Boolean,
    message: String
  ) {
    val arr = readJsonArray(auditFile)
    val item = JSONObject().apply {
      put("id", UUID.randomUUID().toString())
      put("timestamp", System.currentTimeMillis())
      put("action", action)
      put("packageName", packageName)
      put("version", version)
      put("success", success)
      put("message", message)
    }
    val next = JSONArray()
    next.put(item)
    for (i in 0 until minOf(arr.length(), 79)) {
      next.put(arr.get(i))
    }
    writeJsonArray(auditFile, next)
  }

  private fun recordBlockedPackage(name: String, reason: String) {
    val obj = readJsonObject(blockedFile)
    obj.put(normalizeName(name), JSONObject().apply {
      put("name", name)
      put("reason", reason)
      put("timestamp", System.currentTimeMillis())
    })
    writeJsonObject(blockedFile, obj)
  }

  private fun readBlockedPackages(): List<Pair<String, String>> {
    val obj = readJsonObject(blockedFile)
    val list = mutableListOf<Pair<String, String>>()
    for (k in obj.keys()) {
      val item = obj.optJSONObject(k) ?: continue
      list.add(item.optString("name", k) to item.optString("reason", ""))
    }
    return list
  }

  private fun readJsonObject(file: File): JSONObject {
    if (!file.exists()) return JSONObject()
    return runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
  }

  private fun writeJsonObject(file: File, obj: JSONObject) {
    file.parentFile?.mkdirs()
    file.writeText(obj.toString(2), Charsets.UTF_8)
  }

  private fun readJsonArray(file: File): JSONArray {
    if (!file.exists()) return JSONArray()
    return runCatching { JSONArray(file.readText(Charsets.UTF_8)) }.getOrElse { JSONArray() }
  }

  private fun writeJsonArray(file: File, arr: JSONArray) {
    file.parentFile?.mkdirs()
    file.writeText(arr.toString(2), Charsets.UTF_8)
  }
}
