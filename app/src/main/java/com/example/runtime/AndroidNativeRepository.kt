package com.example.runtime

import android.content.Context
import com.example.data.model.NativeRepoCatalogItem
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import org.json.JSONObject

data class NativeRepoArtifact(
  val abi: String,
  val filename: String,
  val assetPath: String,
  val sha256: String,
  val sizeBytes: Long,
  val fileCount: Int,
  val soCount: Int
)

data class NativeRepoPackageEntry(
  val key: String,
  val name: String,
  val version: String,
  val summary: String,
  val isNative: Boolean,
  val isSupportLib: Boolean,
  val minApi: Int,
  val dependencies: List<String>,
  val importCheck: String,
  val artifacts: Map<String, NativeRepoArtifact>
)

data class UnavailableNativePackage(
  val key: String,
  val displayName: String,
  val latestKnownChaquopy: String,
  val reason: String,
  val buildRecipe: String,
  val alternative: String
)

class AndroidNativeRepository(private val context: Context) {

  private var cachedManifest: JSONObject? = null

  private fun normalizeKey(name: String): String =
    name.trim().lowercase().replace(Regex("[-_.]+"), "-")

  private fun openAssetOrFallback(assetPath: String): InputStream? {
    runCatching { return context.assets.open(assetPath) }
    val candidates = listOf(
      File("src/main/assets/$assetPath"),
      File("app/src/main/assets/$assetPath")
    )
    return candidates.firstOrNull { it.exists() && it.isFile }?.inputStream()
  }

  private fun loadManifest(): JSONObject? {
    cachedManifest?.let { return it }
    val raw = openAssetOrFallback("native_repo/repo_manifest.json")?.bufferedReader()?.use { it.readText() }
      ?: return null
    return runCatching { JSONObject(raw) }.getOrNull()?.also { cachedManifest = it }
  }

  fun getSupportedAbisInRepo(): List<String> {
    val arr = loadManifest()?.optJSONArray("supported_abis") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
  }

  fun findPackage(packageName: String): NativeRepoPackageEntry? {
    val manifest = loadManifest() ?: return null
    val pkgs = manifest.optJSONObject("packages") ?: return null
    val key = normalizeKey(packageName)
    val canonicalKey = when (key) {
      "pil" -> "pillow"
      "mpl", "pyplot", "pylab" -> "matplotlib"
      else -> key
    }
    val obj = pkgs.optJSONObject(canonicalKey) ?: return null
    return parsePackageEntry(canonicalKey, obj)
  }

  fun findUnavailableNotice(packageName: String): UnavailableNativePackage? {
    val manifest = loadManifest() ?: return null
    val unavail = manifest.optJSONObject("unavailable_packages") ?: return null
    val key = normalizeKey(packageName)
    val canonicalKey = when (key) {
      "cv2", "opencv" -> "opencv-python"
      "sklearn" -> "scikit-learn"
      else -> key
    }
    val obj = unavail.optJSONObject(canonicalKey) ?: return null
    return UnavailableNativePackage(
      key = canonicalKey,
      displayName = obj.optString("display_name", canonicalKey),
      latestKnownChaquopy = obj.optString("latest_known_chaquopy", ""),
      reason = obj.optString("reason", ""),
      buildRecipe = obj.optString("build_recipe", ""),
      alternative = obj.optString("alternative", "")
    )
  }

  fun resolveArtifactForDevice(
    entry: NativeRepoPackageEntry,
    deviceAbis: List<String>,
    apiLevel: Int
  ): NativeRepoArtifact? {
    if (apiLevel < entry.minApi) return null
    entry.artifacts["any"]?.let { return it }
    for (abi in deviceAbis) {
      entry.artifacts[abi]?.let { return it }
    }
    return null
  }

  fun listCatalog(deviceAbis: List<String>, apiLevel: Int): List<NativeRepoCatalogItem> {
    val manifest = loadManifest() ?: return emptyList()
    val items = mutableListOf<NativeRepoCatalogItem>()

    val pkgs = manifest.optJSONObject("packages")
    if (pkgs != null) {
      for (key in pkgs.keys()) {
        val obj = pkgs.optJSONObject(key) ?: continue
        val entry = parsePackageEntry(key, obj)
        if (entry.isSupportLib || !entry.isNative) continue
        val artifact = resolveArtifactForDevice(entry, deviceAbis, apiLevel)
        val abis = entry.artifacts.keys.filter { it != "any" }
        items.add(
          NativeRepoCatalogItem(
            name = entry.name,
            version = entry.version,
            summary = entry.summary,
            supportedAbis = abis,
            sizeBytes = artifact?.sizeBytes ?: entry.artifacts.values.firstOrNull()?.sizeBytes ?: 0L,
            minApiLevel = entry.minApi,
            isAvailableForDevice = artifact != null,
            requiresNdkBuild = false,
            isSupportLib = false,
            reason = if (artifact == null) {
              "يتطلب معمارية (${abis.joinToString(", ")}) و Android API ${entry.minApi}+."
            } else {
              "جاهز للتثبيت الفوري (${artifact.abi} • ${artifact.soCount} ملف .so موثق بـ SHA-256)"
            }
          )
        )
      }
    }

    val unavail = manifest.optJSONObject("unavailable_packages")
    if (unavail != null) {
      for (key in unavail.keys()) {
        val obj = unavail.optJSONObject(key) ?: continue
        items.add(
          NativeRepoCatalogItem(
            name = obj.optString("display_name", key),
            version = obj.optString("latest_known_chaquopy", "غير متوفر لـ cp311"),
            summary = "يتطلب بناءً مسبقاً عبر Android NDK ليتوافق مع Python 3.11",
            supportedAbis = emptyList(),
            sizeBytes = 0L,
            minApiLevel = 24,
            isAvailableForDevice = false,
            requiresNdkBuild = true,
            reason = obj.optString("reason", ""),
            alternative = obj.optString("alternative", "")
          )
        )
      }
    }

    return items.sortedWith(compareBy<NativeRepoCatalogItem> { it.requiresNdkBuild }.thenBy { it.name.lowercase() })
  }

  fun copyArtifactToFileAndVerify(
    artifact: NativeRepoArtifact,
    destFile: File
  ): Pair<Boolean, String> {
    val input = openAssetOrFallback(artifact.assetPath)
      ?: return false to "تعذر العثور على الحزمة المدمجة في المستودع: ${artifact.assetPath}"
    destFile.parentFile?.mkdirs()
    val tmp = File(destFile.parentFile, "${destFile.name}.tmp")
    return try {
      val digest = MessageDigest.getInstance("SHA-256")
      input.use { stream ->
        tmp.outputStream().use { out ->
          val buf = ByteArray(16 * 1024)
          while (true) {
            val read = stream.read(buf)
            if (read <= 0) break
            digest.update(buf, 0, read)
            out.write(buf, 0, read)
          }
        }
      }
      val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
      if (!actualSha.equals(artifact.sha256, ignoreCase = true)) {
        tmp.delete()
        false to "فشل التحقق من سلامة الملف (SHA-256 mismatch) لـ ${artifact.filename}."
      } else {
        if (destFile.exists()) destFile.delete()
        if (!tmp.renameTo(destFile)) {
          tmp.copyTo(destFile, overwrite = true)
          tmp.delete()
        }
        true to "تم التحقق من SHA-256 لـ ${artifact.filename}"
      }
    } catch (e: Exception) {
      tmp.delete()
      false to "خطأ أثناء نسخ أو فحص الحزمة: ${e.message}"
    }
  }

  fun verifyElfMatchesAbi(soFile: File, expectedAbi: String): Boolean {
    if (expectedAbi == "any") return true
    if (!soFile.exists() || soFile.length() < 20L) return false
    val header = ByteArray(20)
    soFile.inputStream().use { input ->
      if (input.read(header) < 20) return false
    }
    // Check ELF magic 0x7F 'E' 'L' 'F'
    if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
      header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte()
    ) {
      return false
    }
    val isLittleEndian = header[5].toInt() == 1
    val b18 = header[18].toInt() and 0xFF
    val b19 = header[19].toInt() and 0xFF
    val machine = if (isLittleEndian) (b18 or (b19 shl 8)) else ((b18 shl 8) or b19)
    val expectedMachine = when (expectedAbi) {
      "arm64-v8a" -> 0xB7   // EM_AARCH64
      "armeabi-v7a" -> 0x28 // EM_ARM
      "x86_64" -> 0x3E      // EM_X86_64
      "x86" -> 0x03         // EM_386
      else -> return true
    }
    return machine == expectedMachine
  }

  private fun parsePackageEntry(key: String, obj: JSONObject): NativeRepoPackageEntry {
    val depsArr = obj.optJSONArray("dependencies")
    val deps = buildList {
      if (depsArr != null) {
        for (i in 0 until depsArr.length()) {
          depsArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
        }
      }
    }
    val artifactsObj = obj.optJSONObject("artifacts")
    val artifacts = buildMap {
      if (artifactsObj != null) {
        for (abiKey in artifactsObj.keys()) {
          val a = artifactsObj.optJSONObject(abiKey) ?: continue
          put(
            abiKey,
            NativeRepoArtifact(
              abi = abiKey,
              filename = a.optString("filename"),
              assetPath = a.optString("asset_path"),
              sha256 = a.optString("sha256"),
              sizeBytes = a.optLong("size_bytes"),
              fileCount = a.optInt("file_count"),
              soCount = a.optInt("so_count")
            )
          )
        }
      }
    }
    return NativeRepoPackageEntry(
      key = key,
      name = obj.optString("name", key),
      version = obj.optString("version", "0.0.0"),
      summary = obj.optString("summary", ""),
      isNative = obj.optBoolean("is_native", false),
      isSupportLib = obj.optBoolean("is_support_lib", false),
      minApi = obj.optInt("min_api", 21),
      dependencies = deps,
      importCheck = obj.optString("import_check", ""),
      artifacts = artifacts
    )
  }
}
