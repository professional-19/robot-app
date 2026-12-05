package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.ProjectFileItem
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject

data class ImportedBotManifest(
  val name: String?,
  val description: String?,
  val entryPoint: String?,
  val iconKey: String?,
  val settingsJson: String?,
  val extractedFilesCount: Int
)

class BotFileManager(private val context: Context) {

  val botsRootDir: File
    get() = File(context.filesDir, "bots").apply { mkdirs() }

  val globalSitePackagesDir: File
    get() {
      val dir = File(context.filesDir, "python_global_site_packages")
      val legacy = File(context.filesDir, "python_packages")
      if (!dir.exists() && legacy.exists()) {
        legacy.renameTo(dir)
      }
      return dir.apply { mkdirs() }
    }

  val extraPythonPackagesDir: File
    get() = globalSitePackagesDir

  val wheelCacheDir: File
    get() = File(context.filesDir, "python_wheel_cache").apply { mkdirs() }

  fun getBotDir(botId: String): File {
    val sanitized = botId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
    return File(botsRootDir, sanitized).apply { mkdirs() }
  }

  fun resolveSafeFile(botDir: File, relativePath: String): File {
    val cleanRel = relativePath.trim().trimStart('/', '\\')
    require(cleanRel.isNotEmpty()) { "مسار الملف لا يمكن أن يكون فارغاً" }
    val rootCanonical = botDir.canonicalFile
    val target = File(rootCanonical, cleanRel).canonicalFile
    require(
      target.path == rootCanonical.path ||
        target.path.startsWith(rootCanonical.path + File.separator)
    ) {
      "رفض الوصول الأمني: المسار خارج مجلد المشروع"
    }
    return target
  }

  fun writeBotFile(botDir: File, relativePath: String, content: String) {
    val target = resolveSafeFile(botDir, relativePath)
    target.parentFile?.mkdirs()
    target.writeText(content, Charsets.UTF_8)
  }

  fun readBotFile(botDir: File, relativePath: String): String {
    val target = resolveSafeFile(botDir, relativePath)
    if (!target.exists() || !target.isFile) return ""
    return target.readText(Charsets.UTF_8)
  }

  fun createDirectory(botDir: File, relativePath: String): Boolean {
    val target = resolveSafeFile(botDir, relativePath)
    return target.mkdirs()
  }

  fun createEmptyFile(botDir: File, relativePath: String, initialContent: String = ""): Boolean {
    val target = resolveSafeFile(botDir, relativePath)
    if (target.exists()) return false
    target.parentFile?.mkdirs()
    target.writeText(initialContent, Charsets.UTF_8)
    return true
  }

  fun deleteBotEntry(botDir: File, relativePath: String): Boolean {
    val target = resolveSafeFile(botDir, relativePath)
    if (target.canonicalFile == botDir.canonicalFile) return false
    return target.deleteRecursively()
  }

  fun renameBotEntry(botDir: File, oldRelativePath: String, newName: String): String? {
    val cleanNew = newName.trim()
    if (cleanNew.isEmpty() || cleanNew.contains("/") || cleanNew.contains("\\")) return null
    val src = resolveSafeFile(botDir, oldRelativePath)
    if (!src.exists()) return null
    val dest = File(src.parentFile, cleanNew)
    val rootCanonical = botDir.canonicalFile
    if (!dest.canonicalFile.path.startsWith(rootCanonical.path + File.separator)) return null
    if (dest.exists()) return null
    return if (src.renameTo(dest)) {
      dest.relativeTo(botDir).invariantSeparatorsPath
    } else null
  }

  fun listProjectFiles(botDir: File): List<ProjectFileItem> {
    if (!botDir.exists()) return emptyList()
    val result = mutableListOf<ProjectFileItem>()
    fun walk(dir: File, depth: Int) {
      val children = dir.listFiles()?.sortedWith(
        compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
      ) ?: return
      for (child in children) {
        if (child.name == "__pycache__" || child.name == ".botfactory_deps_log.json") continue
        val rel = child.relativeTo(botDir).invariantSeparatorsPath
        result.add(
          ProjectFileItem(
            relativePath = rel,
            name = child.name,
            isDirectory = child.isDirectory,
            sizeBytes = if (child.isFile) child.length() else 0L,
            lastModified = child.lastModified(),
            depth = depth
          )
        )
        if (child.isDirectory) {
          walk(child, depth + 1)
        }
      }
    }
    walk(botDir, 0)
    return result
  }

  fun duplicateBotFolder(sourceDir: File, targetDir: File) {
    if (!sourceDir.exists()) {
      targetDir.mkdirs()
      return
    }
    sourceDir.copyRecursively(targetDir, overwrite = true)
  }

  fun deleteBotFolder(botDir: File) {
    if (botDir.exists()) {
      botDir.deleteRecursively()
    }
  }

  fun importSingleFileFromUri(botDir: File, uri: Uri, targetRelativePath: String? = null): String {
    val fileName = targetRelativePath ?: queryDisplayName(uri) ?: "imported_${System.currentTimeMillis()}.py"
    val target = resolveSafeFile(botDir, fileName)
    target.parentFile?.mkdirs()
    context.contentResolver.openInputStream(uri)?.use { input ->
      target.outputStream().use { output ->
        input.copyTo(output)
      }
    } ?: error("تعذر فتح الملف المختار")
    return target.relativeTo(botDir).invariantSeparatorsPath
  }

  fun exportSingleFileToUri(botDir: File, relativePath: String, destUri: Uri) {
    val src = resolveSafeFile(botDir, relativePath)
    require(src.exists() && src.isFile) { "الملف غير موجود" }
    context.contentResolver.openOutputStream(destUri)?.use { out ->
      src.inputStream().use { input ->
        input.copyTo(out)
      }
    } ?: error("تعذر الكتابة إلى وجهة التصدير")
  }

  fun exportBotToZip(
    botDir: File,
    outputStream: OutputStream,
    botName: String,
    botDescription: String,
    entryPoint: String,
    iconKey: String,
    settingsJson: String
  ) {
    val manifestJson = JSONObject().apply {
      put("name", botName)
      put("description", botDescription)
      put("entryPoint", entryPoint)
      put("iconKey", iconKey)
      put("language", "PYTHON_3_11")
      put("settings", runCatching { JSONObject(settingsJson) }.getOrElse { JSONObject() })
    }.toString(2)

    ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
      zos.putNextEntry(ZipEntry("bot_manifest.json"))
      zos.write(manifestJson.toByteArray(Charsets.UTF_8))
      zos.closeEntry()

      if (botDir.exists()) {
        botDir.walkTopDown()
          .filter {
            it.isFile &&
              !it.path.contains("__pycache__") &&
              it.name != "bot_manifest.json" &&
              it.name != ".botfactory_deps_log.json"
          }
          .forEach { file ->
            val relPath = file.relativeTo(botDir).invariantSeparatorsPath
            zos.putNextEntry(ZipEntry(relPath))
            file.inputStream().use { it.copyTo(zos) }
            zos.closeEntry()
          }
      }
    }
  }

  fun exportBotToUri(
    botDir: File,
    destUri: Uri,
    botName: String,
    botDescription: String,
    entryPoint: String,
    iconKey: String,
    settingsJson: String
  ) {
    context.contentResolver.openOutputStream(destUri)?.use { out ->
      exportBotToZip(botDir, out, botName, botDescription, entryPoint, iconKey, settingsJson)
    } ?: error("تعذر إنشاء ملف ZIP في الوجهة المحددة")
  }

  fun importBotFromZip(inputStream: InputStream, targetBotDir: File): ImportedBotManifest {
    targetBotDir.mkdirs()
    val rootCanonical = targetBotDir.canonicalFile
    var extractedCount = 0
    var manifestJson: JSONObject? = null
    val extractedEntries = mutableListOf<String>()

    ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        val rawName = entry.name.replace('\\', '/').trimStart('/')
        if (rawName.isNotEmpty() && !rawName.contains("__MACOSX") && !rawName.contains("__pycache__")) {
          val destFile = File(rootCanonical, rawName).canonicalFile
          if (!destFile.path.startsWith(rootCanonical.path + File.separator)) {
            throw SecurityException("تم اكتشاف مسار غير آمن داخل الأرشيف: $rawName")
          }
          if (entry.isDirectory) {
            destFile.mkdirs()
          } else {
            destFile.parentFile?.mkdirs()
            val bytes = zis.readBytes()
            if (rawName == "bot_manifest.json") {
              manifestJson = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            } else {
              destFile.writeBytes(bytes)
              extractedEntries.add(rawName)
              extractedCount++
            }
          }
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    // If archive had a single top-level folder (e.g., my_bot/main.py), unwrap if main.py isn't at root
    if (extractedCount > 0 && !File(rootCanonical, "main.py").exists()) {
      val topDirs = rootCanonical.listFiles()?.filter { it.isDirectory } ?: emptyList()
      val topFiles = rootCanonical.listFiles()?.filter { it.isFile } ?: emptyList()
      if (topDirs.size == 1 && topFiles.isEmpty()) {
        val innerDir = topDirs.first()
        innerDir.listFiles()?.forEach { item ->
          item.copyRecursively(File(rootCanonical, item.name), overwrite = true)
        }
        innerDir.deleteRecursively()
        val innerManifest = File(rootCanonical, "bot_manifest.json")
        if (manifestJson == null && innerManifest.exists()) {
          manifestJson = runCatching { JSONObject(innerManifest.readText()) }.getOrNull()
        }
      }
    }

    // Ensure at least main.py exists if archive had no Python file
    if (!File(rootCanonical, "main.py").exists()) {
      val firstPy = rootCanonical.walkTopDown().firstOrNull { it.isFile && it.extension == "py" }
      if (firstPy == null) {
        File(rootCanonical, "main.py").writeText(
          "# Bot imported from ZIP\nprint('Imported bot ready!')\n",
          Charsets.UTF_8
        )
        extractedCount++
      }
    }

    val fallbackEntry = if (File(rootCanonical, "main.py").exists()) {
      "main.py"
    } else {
      rootCanonical.walkTopDown().firstOrNull { it.isFile && it.extension == "py" }
        ?.relativeTo(rootCanonical)?.invariantSeparatorsPath ?: "main.py"
    }

    val m = manifestJson
    val settingsStr = m?.optJSONObject("settings")?.toString() ?: "{}"
    return ImportedBotManifest(
      name = m?.optString("name")?.takeIf { it.isNotBlank() },
      description = m?.optString("description")?.takeIf { it.isNotBlank() },
      entryPoint = m?.optString("entryPoint")?.takeIf { it.isNotBlank() } ?: fallbackEntry,
      iconKey = m?.optString("iconKey")?.takeIf { it.isNotBlank() },
      settingsJson = settingsStr,
      extractedFilesCount = extractedCount
    )
  }

  fun importBotFromUri(uri: Uri, targetBotDir: File): ImportedBotManifest {
    val stream = context.contentResolver.openInputStream(uri)
      ?: error("تعذر فتح ملف ZIP المختار")
    return stream.use { importBotFromZip(it, targetBotDir) }
  }

  fun queryDisplayName(uri: Uri): String? {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
      val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
      if (idx >= 0 && cursor.moveToFirst()) {
        return cursor.getString(idx)
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
  }
}
