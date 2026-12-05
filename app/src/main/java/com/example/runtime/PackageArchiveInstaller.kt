package com.example.runtime

import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

data class ArchivePackageMetadata(
  val name: String? = null,
  val version: String? = null,
  val summary: String = "",
  val dependencies: List<String> = emptyList()
)

sealed interface SourceArchiveExtractResult {
  data class Success(
    val extractedFiles: List<String>,
    val packageName: String,
    val version: String,
    val summary: String,
    val dependencies: List<String>
  ) : SourceArchiveExtractResult

  data class RequiresNativeCompilation(
    val packageName: String,
    val reason: String
  ) : SourceArchiveExtractResult

  data class Failure(val error: String) : SourceArchiveExtractResult
}

object PackageArchiveInstaller {

  private val IGNORED_TOP_DIRS = setOf(
    "test", "tests", "testing", "doc", "docs", "documentation",
    "example", "examples", "sample", "samples", "benchmark", "benchmarks",
    "build", "dist", ".git", ".github", ".gitlab", ".vscode", ".idea",
    "__pycache__", "ci", "scripts", "tools"
  )

  private val IGNORED_ROOT_PY_FILES = setOf(
    "setup.py", "conftest.py", "noxfile.py", "fabfile.py", "tasks.py", "manage.py"
  )

  fun extractWheelToDir(wheelFile: File, destRoot: File): List<String> {
    val canonicalRoot = destRoot.canonicalFile
    canonicalRoot.mkdirs()
    val extracted = mutableListOf<String>()
    ZipInputStream(BufferedInputStream(wheelFile.inputStream())).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        val rel = entry.name.replace('\\', '/').trimStart('/')
        if (rel.isNotEmpty()) {
          val outFile = File(canonicalRoot, rel).canonicalFile
          if (!outFile.path.startsWith(canonicalRoot.path + File.separator) && outFile != canonicalRoot) {
            throw SecurityException("مسار غير آمن داخل الحزمة: $rel")
          }
          if (entry.isDirectory) {
            outFile.mkdirs()
          } else {
            outFile.parentFile?.mkdirs()
            outFile.outputStream().use { out -> zis.copyTo(out) }
            extracted.add(rel)
          }
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }
    return extracted
  }

  fun readWheelMetadata(wheelFile: File): ArchivePackageMetadata {
    var result = ArchivePackageMetadata()
    runCatching {
      ZipInputStream(BufferedInputStream(wheelFile.inputStream())).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          val name = entry.name.replace('\\', '/')
          if (!entry.isDirectory && name.endsWith(".dist-info/METADATA")) {
            val text = zis.readBytes().toString(Charsets.UTF_8)
            result = parseRfc822Metadata(text)
            break
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
    }
    return result
  }

  fun extractSourceArchiveToDir(
    archiveFile: File,
    destRoot: File,
    stagingParent: File,
    packageHint: String
  ): SourceArchiveExtractResult {
    val stagingDir = File(stagingParent, "src_stage_${UUID.randomUUID()}")
    stagingDir.mkdirs()
    return try {
      val lowerName = archiveFile.name.lowercase()
      when {
        lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") -> {
          extractTarGz(archiveFile, stagingDir)
        }
        lowerName.endsWith(".tar") -> {
          BufferedInputStream(archiveFile.inputStream()).use { extractTarStream(it, stagingDir) }
        }
        else -> {
          extractWheelToDir(archiveFile, stagingDir)
        }
      }

      // Unwrap single top-level directory (typical for GitHub zipball / PyPI sdist)
      val projectRoot = unwrapTopDirectory(stagingDir)
      val meta = extractProjectMetadata(projectRoot, packageHint)
      val pkgName = meta.name?.takeIf { it.isNotBlank() } ?: packageHint
      val version = meta.version?.takeIf { it.isNotBlank() } ?: "0.0.0"

      val pythonSourceRoot = locatePythonSourceRoot(projectRoot, pkgName)
      val copiedRelPaths = collectAndCopyPythonArtifacts(
        sourceRoot = pythonSourceRoot,
        projectRoot = projectRoot,
        destRoot = destRoot,
        pkgName = pkgName
      )

      if (copiedRelPaths.isEmpty()) {
        val hasNativeSources = hasNativeExtensionFiles(projectRoot)
        if (hasNativeSources) {
          return SourceArchiveExtractResult.RequiresNativeCompilation(
            packageName = pkgName,
            reason = "المصدر يحتوي على شيفرة C/C++/Rust تتطلب تصريف Android NDK ولا يحتوي على وحدات Pure-Python قابلة للتشغيل مباشرة."
          )
        }
        return SourceArchiveExtractResult.Failure(
          "لم يتم العثور على ملفات Python صالحة (.py) داخل الأرشيف ${archiveFile.name}."
        )
      }

      // Check if setup.py strictly requires C/Rust compilation inside the copied modules
      val nativeRequired = checkStrictNativeExtensionRequired(projectRoot, copiedRelPaths)
      if (nativeRequired != null) {
        copiedRelPaths.forEach { File(destRoot, it).delete() }
        return SourceArchiveExtractResult.RequiresNativeCompilation(
          packageName = pkgName,
          reason = nativeRequired
        )
      }

      // Write synthetic .dist-info/METADATA so importlib.metadata & pip list recognize it
      val distSlug = pkgName.trim().replace(Regex("[-_.]+"), "_")
      val distVer = version.replace(Regex("[^A-Za-z0-9._+-]"), "_")
      val distInfoRel = "$distSlug-$distVer.dist-info/METADATA"
      val distInfoFile = File(destRoot, distInfoRel)
      distInfoFile.parentFile?.mkdirs()
      val metadataContent = buildString {
        appendLine("Metadata-Version: 2.1")
        appendLine("Name: $pkgName")
        appendLine("Version: $version")
        if (meta.summary.isNotBlank()) appendLine("Summary: ${meta.summary.replace('\n', ' ')}")
        meta.dependencies.forEach { dep ->
          appendLine("Requires-Dist: $dep")
        }
      }
      distInfoFile.writeText(metadataContent, Charsets.UTF_8)

      val allFiles = (copiedRelPaths + distInfoRel).distinct()
      SourceArchiveExtractResult.Success(
        extractedFiles = allFiles,
        packageName = pkgName,
        version = version,
        summary = meta.summary.ifBlank { "مكتبة مثبتة من المصدر (${archiveFile.name})" },
        dependencies = meta.dependencies
      )
    } catch (e: Exception) {
      SourceArchiveExtractResult.Failure("تعذر فك أرشيف المصدر: ${e.message}")
    } finally {
      stagingDir.deleteRecursively()
    }
  }

  private fun unwrapTopDirectory(root: File): File {
    var current = root
    repeat(2) {
      val children = current.listFiles()?.filter { !it.name.startsWith(".") && it.name != "__MACOSX" }.orEmpty()
      if (children.size == 1 && children[0].isDirectory) {
        val single = children[0]
        // Do not unwrap if this single directory IS the Python package itself
        val isPackageItself = File(single, "__init__.py").exists() &&
          !File(single, "setup.py").exists() &&
          !File(single, "pyproject.toml").exists() &&
          !File(single, "PKG-INFO").exists()
        if (!isPackageItself) {
          current = single
        } else {
          return current
        }
      } else {
        return current
      }
    }
    return current
  }

  private fun locatePythonSourceRoot(projectRoot: File, pkgName: String): File {
    val srcDir = File(projectRoot, "src")
    if (srcDir.exists() && srcDir.isDirectory) {
      val hasPyInSrc = srcDir.listFiles()?.any { child ->
        (child.isDirectory && File(child, "__init__.py").exists()) ||
          (child.isFile && child.extension.equals("py", ignoreCase = true))
      } == true
      if (hasPyInSrc) return srcDir
    }
    val libDir = File(projectRoot, "lib")
    if (libDir.exists() && libDir.isDirectory) {
      val slug = pkgName.lowercase().replace("-", "_")
      if (File(libDir, "$slug/__init__.py").exists() || File(libDir, "$slug.py").exists()) {
        return libDir
      }
    }
    return projectRoot
  }

  private fun collectAndCopyPythonArtifacts(
    sourceRoot: File,
    projectRoot: File,
    destRoot: File,
    pkgName: String
  ): List<String> {
    val canonicalDest = destRoot.canonicalFile
    canonicalDest.mkdirs()
    val copied = mutableListOf<String>()

    fun copyTree(srcDir: File, relPrefix: String) {
      srcDir.walkTopDown()
        .filter { it.isFile }
        .forEach { file ->
          val relInSrc = file.relativeTo(srcDir).invariantSeparatorsPath
          if (relInSrc.contains("__pycache__/") || relInSrc.endsWith(".pyc")) return@forEach
          val ext = file.extension.lowercase()
          if (ext in setOf("c", "cpp", "cc", "cxx", "h", "hpp", "rs", "pyx", "pxd", "o", "a")) return@forEach
          val targetRel = "$relPrefix/$relInSrc"
          val targetFile = File(canonicalDest, targetRel).canonicalFile
          if (!targetFile.path.startsWith(canonicalDest.path + File.separator)) return@forEach
          targetFile.parentFile?.mkdirs()
          file.copyTo(targetFile, overwrite = true)
          copied.add(targetRel)
        }
    }

    val children = sourceRoot.listFiles().orEmpty()
    // 1. Copy package directories containing __init__.py (or matching packageHint with .py files)
    val pkgSlug = pkgName.lowercase().replace("-", "_")
    for (child in children) {
      if (child.isDirectory) {
        val lower = child.name.lowercase()
        if (lower in IGNORED_TOP_DIRS || lower.startsWith(".") || lower.endsWith(".egg-info")) continue
        val hasInit = File(child, "__init__.py").exists()
        val hasAnyPy = hasInit || child.walkTopDown().any { it.isFile && it.extension.equals("py", ignoreCase = true) }
        if (hasInit || (lower == pkgSlug && hasAnyPy)) {
          copyTree(child, child.name)
        }
      }
    }

    // 2. Copy root-level Python modules (skipping setup.py, conftest.py, etc.)
    for (child in children) {
      if (child.isFile && child.extension.equals("py", ignoreCase = true)) {
        val lower = child.name.lowercase()
        if (lower in IGNORED_ROOT_PY_FILES) continue
        val targetFile = File(canonicalDest, child.name).canonicalFile
        if (targetFile.path.startsWith(canonicalDest.path + File.separator)) {
          targetFile.parentFile?.mkdirs()
          child.copyTo(targetFile, overwrite = true)
          copied.add(child.name)
        }
      }
    }

    // 3. Fallback: if nothing copied and sourceRoot itself has a single folder of .py files
    if (copied.isEmpty() && sourceRoot == projectRoot) {
      val pyFiles = projectRoot.listFiles()?.filter { it.isFile && it.extension.equals("py", ignoreCase = true) }.orEmpty()
      if (pyFiles.isNotEmpty()) {
        for (py in pyFiles) {
          val targetFile = File(canonicalDest, py.name).canonicalFile
          py.copyTo(targetFile, overwrite = true)
          copied.add(py.name)
        }
      }
    }

    return copied
  }

  private fun hasNativeExtensionFiles(root: File): Boolean =
    root.walkTopDown().any { f ->
      f.isFile && f.extension.lowercase() in setOf("c", "cpp", "cc", "cxx", "rs", "pyx")
    }

  private fun checkStrictNativeExtensionRequired(projectRoot: File, copiedRelPaths: List<String>): String? {
    val setupPy = File(projectRoot, "setup.py")
    if (!setupPy.exists()) return null
    val content = runCatching { setupPy.readText(Charsets.UTF_8) }.getOrDefault("")
    val declaresExt = content.contains("ext_modules") &&
      (content.contains("Extension(") || content.contains("cythonize(") || content.contains("RustExtension("))
    if (!declaresExt) return null
    val hasOptionalFlag = content.contains("optional=True") || content.contains("try:")
    val hasCFiles = hasNativeExtensionFiles(projectRoot)
    if (hasCFiles && !hasOptionalFlag && copiedRelPaths.none { it.endsWith("__init__.py") }) {
      return "تحتوي الحزمة على وحدات C/C++/Rust إلزامية (ext_modules) تتطلب بناءً بـ Android NDK."
    }
    return null
  }

  private fun extractProjectMetadata(root: File, packageHint: String): ArchivePackageMetadata {
    var name: String? = null
    var version: String? = null
    var summary = ""
    val deps = linkedSetOf<String>()

    // 1. PKG-INFO or METADATA
    val pkgInfo = listOf(File(root, "PKG-INFO"), File(root, "METADATA")).firstOrNull { it.exists() }
    if (pkgInfo != null) {
      val parsed = parseRfc822Metadata(runCatching { pkgInfo.readText(Charsets.UTF_8) }.getOrDefault(""))
      name = parsed.name
      version = parsed.version
      summary = parsed.summary
      deps.addAll(parsed.dependencies)
    }

    // 2. pyproject.toml
    val pyproject = File(root, "pyproject.toml")
    if (pyproject.exists()) {
      val text = runCatching { pyproject.readText(Charsets.UTF_8) }.getOrDefault("")
      if (name.isNullOrBlank()) {
        name = Regex("""(?m)^\s*name\s*=\s*["']([^"']+)["']""").find(text)?.groupValues?.getOrNull(1)
      }
      if (version.isNullOrBlank()) {
        version = Regex("""(?m)^\s*version\s*=\s*["']([^"']+)["']""").find(text)?.groupValues?.getOrNull(1)
      }
      if (summary.isBlank()) {
        summary = Regex("""(?m)^\s*description\s*=\s*["']([^"']+)["']""").find(text)?.groupValues?.getOrNull(1).orEmpty()
      }
      val depsBlock = Regex("""(?s)\bdependencies\s*=\s*\[(.*?)]""").find(text)?.groupValues?.getOrNull(1)
      if (!depsBlock.isNullOrBlank()) {
        Regex("""["']([^"']+)["']""").findAll(depsBlock).forEach { m ->
          val rawDep = m.groupValues[1].trim()
          if (!rawDep.contains(";") && rawDep.isNotBlank()) {
            val clean = rawDep.split(Regex("[<>=!~\\[\\s]"), limit = 2).firstOrNull()?.trim()
            if (!clean.isNullOrBlank()) deps.add(clean)
          }
        }
      }
    }

    // 3. setup.cfg
    val setupCfg = File(root, "setup.cfg")
    if (setupCfg.exists()) {
      val text = runCatching { setupCfg.readText(Charsets.UTF_8) }.getOrDefault("")
      if (name.isNullOrBlank()) {
        name = Regex("""(?m)^\s*name\s*=\s*([^\r\n#]+)""").find(text)?.groupValues?.getOrNull(1)?.trim()
      }
      if (version.isNullOrBlank()) {
        val ver = Regex("""(?m)^\s*version\s*=\s*([^\r\n#]+)""").find(text)?.groupValues?.getOrNull(1)?.trim()
        if (!ver.isNullOrBlank() && !ver.startsWith("attr:") && !ver.startsWith("file:")) {
          version = ver
        }
      }
      if (summary.isBlank()) {
        summary = Regex("""(?m)^\s*description\s*=\s*([^\r\n#]+)""").find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
      }
      val reqSection = Regex("""(?s)install_requires\s*=\s*(.*?)(?:\n\[|\z)""").find(text)?.groupValues?.getOrNull(1)
      if (!reqSection.isNullOrBlank()) {
        reqSection.lines()
          .map { it.substringBefore('#').trim() }
          .filter { it.isNotBlank() && !it.contains("=") && !it.contains(";") }
          .forEach { line ->
            val clean = line.split(Regex("[<>=!~\\[\\s]"), limit = 2).firstOrNull()?.trim()
            if (!clean.isNullOrBlank() && clean.matches(Regex("[A-Za-z0-9._-]+"))) deps.add(clean)
          }
      }
    }

    // 4. setup.py fallback regex
    val setupPy = File(root, "setup.py")
    if (setupPy.exists()) {
      val text = runCatching { setupPy.readText(Charsets.UTF_8) }.getOrDefault("")
      if (name.isNullOrBlank()) {
        name = Regex("""name\s*=\s*["']([A-Za-z0-9._-]+)["']""").find(text)?.groupValues?.getOrNull(1)
      }
      if (version.isNullOrBlank()) {
        version = Regex("""version\s*=\s*["']([0-9][A-Za-z0-9._+-]*)["']""").find(text)?.groupValues?.getOrNull(1)
      }
      if (summary.isBlank()) {
        summary = Regex("""description\s*=\s*["']([^"'\n]{3,160})["']""").find(text)?.groupValues?.getOrNull(1).orEmpty()
      }
      val instBlock = Regex("""(?s)install_requires\s*=\s*\[(.*?)]""").find(text)?.groupValues?.getOrNull(1)
      if (!instBlock.isNullOrBlank()) {
        Regex("""["']([^"']+)["']""").findAll(instBlock).forEach { m ->
          val rawDep = m.groupValues[1].trim()
          if (!rawDep.contains(";") && rawDep.isNotBlank()) {
            val clean = rawDep.split(Regex("[<>=!~\\[\\s]"), limit = 2).firstOrNull()?.trim()
            if (!clean.isNullOrBlank()) deps.add(clean)
          }
        }
      }
    }

    // 5. requirements.txt inside repo
    val reqTxt = File(root, "requirements.txt")
    if (reqTxt.exists()) {
      runCatching { reqTxt.readText(Charsets.UTF_8) }.getOrDefault("")
        .lines()
        .map { it.substringBefore('#').trim() }
        .filter { it.isNotBlank() && !it.startsWith("-") && !it.contains(";") }
        .forEach { line ->
          val clean = line.split(Regex("[<>=!~\\[\\s@]"), limit = 2).firstOrNull()?.trim()
          if (!clean.isNullOrBlank() && clean.matches(Regex("[A-Za-z0-9._-]+"))) {
            deps.add(clean)
          }
        }
    }

    val finalName = name?.takeIf { it.isNotBlank() } ?: packageHint
    return ArchivePackageMetadata(
      name = finalName,
      version = version?.takeIf { it.isNotBlank() } ?: "1.0.0",
      summary = summary,
      dependencies = deps.filter { !it.equals(finalName, ignoreCase = true) }
    )
  }

  fun parseRfc822Metadata(text: String): ArchivePackageMetadata {
    var name: String? = null
    var version: String? = null
    var summary = ""
    val deps = linkedSetOf<String>()
    for (line in text.lines()) {
      if (line.isBlank()) break // End of RFC 822 headers
      val idx = line.indexOf(':')
      if (idx <= 0) continue
      val key = line.substring(0, idx).trim().lowercase()
      val value = line.substring(idx + 1).trim()
      when (key) {
        "name" -> if (name.isNullOrBlank()) name = value
        "version" -> if (version.isNullOrBlank()) version = value
        "summary" -> if (summary.isBlank()) summary = value
        "requires-dist" -> {
          if (!value.contains(";")) {
            val depName = value.split(Regex("[<>=!~\\[\\s]"), limit = 2).firstOrNull()?.trim()
            if (!depName.isNullOrBlank()) deps.add(depName)
          }
        }
      }
    }
    return ArchivePackageMetadata(
      name = name,
      version = version,
      summary = summary,
      dependencies = deps.toList()
    )
  }

  private fun extractTarGz(archiveFile: File, destRoot: File) {
    GZIPInputStream(BufferedInputStream(archiveFile.inputStream())).use { gzis ->
      extractTarStream(gzis, destRoot)
    }
  }

  private fun extractTarStream(input: InputStream, destRoot: File) {
    val canonicalRoot = destRoot.canonicalFile
    canonicalRoot.mkdirs()
    val header = ByteArray(512)
    var nextLongName: String? = null

    while (true) {
      val read = readFully(input, header)
      if (read < 512 || header.all { it == 0.toByte() }) break

      val typeFlag = header[156].toInt().toChar()
      val rawName = readTarString(header, 0, 100)
      val prefix = readTarString(header, 345, 155)
      val combinedName = nextLongName ?: if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
      nextLongName = null

      val size = parseTarOctal(header, 124, 12)
      val paddedSkip = ((size + 511L) / 512L) * 512L

      when (typeFlag) {
        'L' -> {
          // GNU tar long filename
          val nameBytes = ByteArray(size.toInt())
          readFully(input, nameBytes)
          val rem = paddedSkip - size
          if (rem > 0) skipFully(input, rem)
          nextLongName = nameBytes.toString(Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
        }
        'x', 'g' -> {
          // PAX extended header
          val paxBytes = ByteArray(size.toInt())
          readFully(input, paxBytes)
          val rem = paddedSkip - size
          if (rem > 0) skipFully(input, rem)
          val paxText = paxBytes.toString(Charsets.UTF_8)
          val pathLine = paxText.lines().firstOrNull { it.contains(" path=") }
          if (pathLine != null) {
            nextLongName = pathLine.substringAfter(" path=").trimEnd('\u0000')
          }
        }
        '5' -> {
          val rel = combinedName.replace('\\', '/').trimStart('/')
          if (rel.isNotEmpty()) {
            val outDir = File(canonicalRoot, rel).canonicalFile
            if (outDir.path.startsWith(canonicalRoot.path + File.separator)) {
              outDir.mkdirs()
            }
          }
          if (paddedSkip > 0) skipFully(input, paddedSkip)
        }
        '0', '\u0000' -> {
          val rel = combinedName.replace('\\', '/').trimStart('/')
          if (rel.isNotEmpty() && size >= 0) {
            val outFile = File(canonicalRoot, rel).canonicalFile
            if (!outFile.path.startsWith(canonicalRoot.path + File.separator)) {
              throw SecurityException("مسار غير آمن داخل الأرشيف: $rel")
            }
            outFile.parentFile?.mkdirs()
            val contentBytes = ByteArray(size.toInt())
            val got = readFully(input, contentBytes)
            outFile.outputStream().use { it.write(contentBytes, 0, got) }
            val rem = paddedSkip - got
            if (rem > 0) skipFully(input, rem)
          } else if (paddedSkip > 0) {
            skipFully(input, paddedSkip)
          }
        }
        else -> {
          if (paddedSkip > 0) skipFully(input, paddedSkip)
        }
      }
    }
  }

  private fun readTarString(buf: ByteArray, offset: Int, len: Int): String {
    var end = offset
    val max = minOf(buf.size, offset + len)
    while (end < max && buf[end] != 0.toByte()) end++
    return String(buf, offset, end - offset, Charsets.UTF_8)
  }

  private fun parseTarOctal(buf: ByteArray, offset: Int, len: Int): Long {
    val s = readTarString(buf, offset, len).trim().trimStart('0')
    if (s.isEmpty()) return 0L
    return s.toLongOrNull(8) ?: 0L
  }

  private fun readFully(input: InputStream, buf: ByteArray): Int {
    var total = 0
    while (total < buf.size) {
      val n = input.read(buf, total, buf.size - total)
      if (n <= 0) break
      total += n
    }
    return total
  }

  private fun skipFully(input: InputStream, bytes: Long) {
    var remaining = bytes
    val scratch = ByteArray(4096)
    while (remaining > 0) {
      val n = input.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
      if (n <= 0) break
      remaining -= n
    }
  }
}
