package com.example.runtime

import com.example.data.model.BotDependencyLogEntry
import com.example.data.model.BotDependencyReport
import com.example.data.model.BotDependencyStatus
import com.example.data.model.BotDetectedDependency
import com.example.data.model.PackageInstallResult
import com.example.data.storage.BotFileManager
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class BotDependencyResolver(
  private val packageManager: PythonPackageManager,
  private val fileManager: BotFileManager
) {

  companion object {
    const val LOG_FILENAME = ".botfactory_deps_log.json"

    private val TRIPLE_DOUBLE_QUOTE = Regex("\"\"\"[\\s\\S]*?\"\"\"")
    private val TRIPLE_SINGLE_QUOTE = Regex("'''[\\s\\S]*?'''")
    private val IMPORT_REGEX = Regex("""^\s*import\s+(.+)$""")
    private val FROM_IMPORT_REGEX = Regex("""^\s*from\s+([A-Za-z0-9_.]+)\s+import\b""")

    private val IMPORT_TO_PYPI = mapOf(
      "bs4" to "beautifulsoup4",
      "pil" to "Pillow",
      "cv2" to "opencv-python",
      "yaml" to "PyYAML",
      "dateutil" to "python-dateutil",
      "dotenv" to "python-dotenv",
      "jwt" to "PyJWT",
      "sklearn" to "scikit-learn",
      "skimage" to "scikit-image",
      "crypto" to "pycryptodome",
      "cryptodome" to "pycryptodomex",
      "openssl" to "pyOpenSSL",
      "docx" to "python-docx",
      "pptx" to "python-pptx",
      "telegram" to "python-telegram-bot",
      "telebot" to "pyTelegramBotAPI",
      "pyrogram" to "Pyrogram",
      "telethon" to "Telethon",
      "aiogram" to "aiogram",
      "discord" to "discord.py",
      "serial" to "pyserial",
      "usb" to "pyusb",
      "fitz" to "PyMuPDF",
      "magic" to "python-magic",
      "multipart" to "python-multipart",
      "slugify" to "python-slugify",
      "attr" to "attrs",
      "pkg_resources" to "setuptools",
      "googleapiclient" to "google-api-python-client",
      "flask_cors" to "Flask-Cors",
      "rest_framework" to "djangorestframework",
      "nacl" to "PyNaCl",
      "websocket" to "websocket-client",
      "websockets" to "websockets",
      "aiofiles" to "aiofiles",
      "qrcode" to "qrcode",
      "barcode" to "python-barcode",
      "openpyxl" to "openpyxl",
      "xlrd" to "xlrd",
      "xlsxwriter" to "XlsxWriter",
      "requests" to "requests",
      "numpy" to "numpy",
      "pandas" to "pandas",
      "lxml" to "lxml",
      "scipy" to "scipy",
      "matplotlib" to "matplotlib",
      "pylab" to "matplotlib",
      "pyplot" to "matplotlib",
      "mpl_toolkits" to "matplotlib",
      "tabulate" to "tabulate",
      "colorama" to "colorama",
      "rich" to "rich",
      "tqdm" to "tqdm",
      "schedule" to "schedule",
      "apscheduler" to "APScheduler",
      "flask" to "Flask",
      "django" to "Django",
      "jinja2" to "Jinja2",
      "markupsafe" to "MarkupSafe",
      "httpx" to "httpx",
      "aiohttp" to "aiohttp",
      "pydantic" to "pydantic",
      "fastapi" to "fastapi",
      "uvicorn" to "uvicorn",
      "sqlalchemy" to "SQLAlchemy",
      "pymongo" to "pymongo",
      "redis" to "redis",
      "dns" to "dnspython",
      "socks" to "PySocks",
      "arabic_reshaper" to "arabic-reshaper",
      "bidi" to "python-bidi",
      "gtts" to "gTTS",
      "edge_tts" to "edge-tts",
      "yt_dlp" to "yt-dlp",
      "youtube_dl" to "youtube-dl",
      "pytube" to "pytube",
      "pytubefix" to "pytubefix",
      "cloudscraper" to "cloudscraper",
      "fake_useragent" to "fake-useragent",
      "curl_cffi" to "curl-cffi",
      "pypdf" to "pypdf",
      "mutagen" to "mutagen",
      "psutil" to "psutil",
      "paramiko" to "paramiko"
    )

    private val IGNORED_RUNTIME_MODULES = setOf(
      "__future__", "__main__", "java", "android", "chaquopy", "bot_runner", "builtins"
    )

    // Python 3.11 standard library modules (must not be treated as PyPI packages)
    val STDLIB_MODULES = setOf(
      "abc", "aifc", "argparse", "array", "ast", "asynchat", "asyncio", "asyncore",
      "atexit", "audioop", "base64", "bdb", "binascii", "bisect", "bz2",
      "calendar", "cgi", "cgitb", "chunk", "cmath", "cmd", "code", "codecs",
      "codeop", "collections", "colorsys", "compileall", "concurrent", "configparser",
      "contextlib", "contextvars", "copy", "copyreg", "cprofile", "profile", "crypt",
      "csv", "ctypes", "curses", "dataclasses", "datetime", "dbm", "decimal",
      "difflib", "dis", "distutils", "doctest", "email", "encodings", "ensurepip",
      "enum", "errno", "faulthandler", "fcntl", "filecmp", "fileinput", "fnmatch",
      "fractions", "ftplib", "functools", "gc", "getopt", "getpass", "gettext",
      "glob", "graphlib", "grp", "gzip", "hashlib", "heapq", "hmac", "html",
      "http", "idlelib", "imaplib", "imghdr", "imp", "importlib", "inspect", "io",
      "ipaddress", "itertools", "json", "keyword", "lib2to3", "linecache", "locale",
      "logging", "lzma", "mailbox", "mailcap", "marshal", "math", "mimetypes",
      "mmap", "modulefinder", "msilib", "msvcrt", "multiprocessing", "netrc",
      "nis", "nntplib", "numbers", "operator", "optparse", "os", "ossaudiodev",
      "pathlib", "pdb", "pickle", "pickletools", "pipes", "pkgutil", "platform",
      "plistlib", "poplib", "posix", "posixpath", "pprint", "pstats", "pty", "pwd",
      "py_compile", "pyclbr", "pydoc", "queue", "quopri", "random", "re",
      "readline", "reprlib", "resource", "rlcompleter", "runpy", "sched", "secrets",
      "select", "selectors", "shelve", "shlex", "shutil", "signal", "site",
      "smtpd", "smtplib", "sndhdr", "socket", "socketserver", "spwd", "sqlite3",
      "sre_compile", "sre_constants", "sre_parse", "ssl", "stat", "statistics",
      "string", "stringprep", "struct", "subprocess", "sunau", "symtable", "sys",
      "sysconfig", "syslog", "tabnanny", "tarfile", "telnetlib", "tempfile",
      "termios", "test", "textwrap", "threading", "time", "timeit", "tkinter",
      "token", "tokenize", "tomllib", "trace", "traceback", "tracemalloc", "tty",
      "turtle", "turtledemo", "types", "typing", "unicodedata", "unittest", "urllib",
      "uu", "uuid", "venv", "warnings", "wave", "weakref", "webbrowser", "winreg",
      "winsound", "wsgiref", "xdrlib", "xml", "xmlrpc", "zipapp", "zipfile",
      "zipimport", "zlib", "zoneinfo", "_thread", "__builtin__"
    )
    val PYTHON_KEYWORDS_AND_BUILTINS = setOf(
      "import", "from", "as", "def", "class", "return", "yield", "if", "elif", "else",
      "for", "while", "break", "continue", "pass", "try", "except", "finally", "raise",
      "with", "async", "await", "lambda", "global", "nonlocal", "assert", "del",
      "in", "is", "not", "and", "or", "true", "false", "none", "print", "len", "range",
      "pip", "pip3", "python", "python3"
    )

    fun mapImportToPyPi(importRoot: String): String {
      val clean = importRoot.trim()
      return IMPORT_TO_PYPI[clean.lowercase()] ?: clean
    }

    fun isStandardOrIgnoredModule(moduleRoot: String): Boolean {
      val lower = moduleRoot.trim().lowercase()
      return lower in STDLIB_MODULES || lower in IGNORED_RUNTIME_MODULES || lower in PYTHON_KEYWORDS_AND_BUILTINS
    }

    fun extractThirdPartyImportsFromCode(
      code: String,
      localModules: Set<String> = emptySet()
    ): List<Pair<String, String>> {
      val cleaned = code.replace(TRIPLE_DOUBLE_QUOTE, "\n").replace(TRIPLE_SINGLE_QUOTE, "\n")
      val out = linkedMapOf<String, Pair<String, String>>()
      cleaned.lines().forEach { rawLine ->
        val line = rawLine.substringBefore('#').trim()
        if (line.isEmpty()) return@forEach

        val fromMatch = FROM_IMPORT_REGEX.find(line)
        if (fromMatch != null) {
          val modulePath = fromMatch.groupValues[1]
          if (!modulePath.startsWith(".")) {
            val root = modulePath.substringBefore('.')
            if (!isStandardOrIgnoredModule(root) && root.lowercase() !in localModules) {
              val pkg = mapImportToPyPi(root)
              out.putIfAbsent(pkg.lowercase().replace("_", "-").replace(".", "-"), root to pkg)
            }
          }
          return@forEach
        }

        val impMatch = IMPORT_REGEX.find(line)
        if (impMatch != null) {
          val parts = impMatch.groupValues[1].split(',')
          for (part in parts) {
            val token = part.trim()
              .substringBefore(" as ")
              .trim()
              .substringBefore('.')
              .trim()
            if (token.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
              if (!isStandardOrIgnoredModule(token) && token.lowercase() !in localModules) {
                val pkg = mapImportToPyPi(token)
                out.putIfAbsent(pkg.lowercase().replace("_", "-").replace(".", "-"), token to pkg)
              }
            }
          }
        }
      }
      return out.values.toList()
    }
  }

  private data class DetectedRequirement(
    val importName: String,
    val packageName: String,
    val installSpec: String,
    val sources: MutableSet<String> = linkedSetOf()
  )

  private fun normalizeName(name: String): String =
    name.trim().lowercase().replace("_", "-").replace(".", "-")

  private fun collectLocalModules(botDir: File): Set<String> {
    val locals = mutableSetOf<String>()
    if (!botDir.exists()) return locals
    botDir.listFiles()?.forEach { child ->
      if (child.isFile && child.extension.equals("py", ignoreCase = true)) {
        locals.add(child.nameWithoutExtension.lowercase())
      } else if (child.isDirectory && child.name != "__pycache__") {
        val hasPy = child.walkTopDown().any { it.isFile && it.extension.equals("py", ignoreCase = true) }
        if (hasPy) locals.add(child.name.lowercase())
      }
    }
    return locals
  }

  private fun stripTripleQuotes(code: String): String =
    code.replace(TRIPLE_DOUBLE_QUOTE, "\n").replace(TRIPLE_SINGLE_QUOTE, "\n")

  private fun detectRequirements(botDir: File): List<DetectedRequirement> {
    if (!botDir.exists()) return emptyList()
    val localModules = collectLocalModules(botDir)
    val byPackageNorm = linkedMapOf<String, DetectedRequirement>()

    fun record(importName: String, pkgName: String, installSpec: String, sourceLabel: String) {
      val norm = normalizeName(pkgName)
      if (norm.isBlank()) return
      val existing = byPackageNorm[norm]
      if (existing != null) {
        existing.sources.add(sourceLabel)
      } else {
        byPackageNorm[norm] = DetectedRequirement(
          importName = importName,
          packageName = pkgName,
          installSpec = installSpec,
          sources = linkedSetOf(sourceLabel)
        )
      }
    }

    // 1. Scan all .py files in botDir
    botDir.walkTopDown()
      .filter { it.isFile && it.extension.equals("py", ignoreCase = true) && !it.path.contains("__pycache__") }
      .sortedBy { it.relativeTo(botDir).invariantSeparatorsPath }
      .forEach { pyFile ->
        val rel = pyFile.relativeTo(botDir).invariantSeparatorsPath
        val raw = runCatching { pyFile.readText(Charsets.UTF_8) }.getOrDefault("")
        val cleaned = stripTripleQuotes(raw)
        cleaned.lines().forEach { rawLine ->
          val line = rawLine.substringBefore('#').trim()
          if (line.isEmpty()) return@forEach

          val fromMatch = FROM_IMPORT_REGEX.find(line)
          if (fromMatch != null) {
            val modulePath = fromMatch.groupValues[1]
            if (!modulePath.startsWith(".")) {
              val root = modulePath.substringBefore('.')
              if (!isStandardOrIgnoredModule(root) && root.lowercase() !in localModules) {
                val pkg = mapImportToPyPi(root)
                record(root, pkg, pkg, rel)
              }
            }
            return@forEach
          }

          val impMatch = IMPORT_REGEX.find(line)
          if (impMatch != null) {
            val parts = impMatch.groupValues[1].split(',')
            for (part in parts) {
              val token = part.trim()
                .substringBefore(" as ")
                .trim()
                .substringBefore('.')
                .trim()
              if (token.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                if (!isStandardOrIgnoredModule(token) && token.lowercase() !in localModules) {
                  val pkg = mapImportToPyPi(token)
                  record(token, pkg, pkg, rel)
                }
              }
            }
          }
        }
      }

    // 2. Scan requirements.txt if present (also honoring -i / --index-url / --extra-index-url and direct URLs)
    val reqFile = File(botDir, "requirements.txt")
    val extraIndexUrls = mutableListOf<String>()
    if (reqFile.exists() && reqFile.isFile) {
      runCatching { reqFile.readText(Charsets.UTF_8) }.getOrDefault("")
        .lines()
        .map { it.substringBefore('#').trim() }
        .filter { it.isNotBlank() }
        .forEach { rawLine ->
          when {
            rawLine.startsWith("--index-url ") || rawLine.startsWith("-i ") -> {
              val url = rawLine.substringAfter(' ').trim()
              if (url.startsWith("http")) extraIndexUrls.add(url)
            }
            rawLine.startsWith("--extra-index-url ") -> {
              val url = rawLine.substringAfter(' ').trim()
              if (url.startsWith("http")) extraIndexUrls.add(url)
            }
            rawLine.startsWith("--find-links ") || rawLine.startsWith("-f ") -> {
              val url = rawLine.substringAfter(' ').trim()
              if (url.startsWith("http")) extraIndexUrls.add(url)
            }
            rawLine.startsWith("-") -> Unit
            else -> {
              val parsed = packageManager.parsePackageTarget(rawLine)
              if (parsed != null) {
                val mapped = if (parsed.directUrl != null) parsed.packageName else mapImportToPyPi(parsed.packageName)
                val trimmedLine = rawLine.trimStart()
                val isCommandOrImport = trimmedLine.startsWith("import ", ignoreCase = true) ||
                  trimmedLine.startsWith("from ", ignoreCase = true) ||
                  trimmedLine.startsWith("pip", ignoreCase = true) ||
                  trimmedLine.startsWith("python", ignoreCase = true)
                val finalSpec = when {
                  parsed.directUrl != null -> rawLine
                  isCommandOrImport -> mapped
                  parsed.requestedVersion == null && mapped != parsed.packageName -> mapped
                  else -> rawLine
                }
                record(parsed.packageName, mapped, finalSpec, "requirements.txt")
              }
            }
          }
        }
    }

    return byPackageNorm.values.toList()
  }

  private fun detectCustomIndexUrls(botDir: File): List<String> {
    val reqFile = File(botDir, "requirements.txt")
    if (!reqFile.exists() || !reqFile.isFile) return emptyList()
    val urls = mutableListOf<String>()
    runCatching { reqFile.readText(Charsets.UTF_8) }.getOrDefault("")
      .lines()
      .map { it.substringBefore('#').trim() }
      .forEach { line ->
        when {
          line.startsWith("--index-url ") || line.startsWith("-i ") ||
            line.startsWith("--extra-index-url ") || line.startsWith("--find-links ") || line.startsWith("-f ") -> {
            val u = line.substringAfter(' ').trim()
            if (u.startsWith("http")) urls.add(u)
          }
        }
      }
    return urls.distinct()
  }

  suspend fun scanBotDependencies(botId: String, botDir: File): BotDependencyReport =
    withContext(Dispatchers.IO) {
      val requirements = detectRequirements(botDir)
      val installedMap = packageManager.listInstalledPackages()
        .associateBy { normalizeName(it.name) }

      val previousLogs = readLogs(botDir)
      val lastStatusByPkg = previousLogs.associateBy { normalizeName(it.packageName) }

      val items = requirements.map { req ->
        val norm = normalizeName(req.packageName)
        val installed = installedMap[norm]
        if (installed != null && !installed.isCorrupted) {
          val wasAuto = lastStatusByPkg[norm]?.status == BotDependencyStatus.AUTO_INSTALLED
          BotDetectedDependency(
            importName = req.importName,
            packageName = installed.name,
            status = if (wasAuto) BotDependencyStatus.AUTO_INSTALLED else BotDependencyStatus.INSTALLED,
            installedVersion = installed.version,
            sourceFiles = req.sources.toList(),
            notes = if (installed.isNative) "مثبتة (Native ${installed.targetAbi ?: ""})".trim() else "جاهزة للاستيراد"
          )
        } else {
          val prev = lastStatusByPkg[norm]
          val status = when {
            installed?.isCorrupted == true -> BotDependencyStatus.MISSING
            prev?.status == BotDependencyStatus.INCOMPATIBLE -> BotDependencyStatus.INCOMPATIBLE
            prev?.status == BotDependencyStatus.FAILED -> BotDependencyStatus.FAILED
            else -> BotDependencyStatus.MISSING
          }
          BotDetectedDependency(
            importName = req.importName,
            packageName = req.packageName,
            status = status,
            installedVersion = null,
            sourceFiles = req.sources.toList(),
            notes = prev?.message?.takeIf { it.isNotBlank() } ?: "غير مثبتة في البيئة المركزية"
          )
        }
      }

      BotDependencyReport(
        botId = botId,
        scannedAt = System.currentTimeMillis(),
        dependencies = items,
        logs = previousLogs
      )
    }

  suspend fun autoInstallMissingDependencies(
    botId: String,
    botDir: File,
    onProgress: (String) -> Unit = {}
  ): BotDependencyReport = withContext(Dispatchers.IO) {
    val requirements = detectRequirements(botDir)
    val installedBefore = packageManager.listInstalledPackages()
      .filter { !it.isCorrupted }
      .associateBy { normalizeName(it.name) }

    if (requirements.isEmpty()) {
      return@withContext BotDependencyReport(
        botId = botId,
        scannedAt = System.currentTimeMillis(),
        dependencies = emptyList(),
        logs = readLogs(botDir)
      )
    }

    val missing = requirements.filter { normalizeName(it.packageName) !in installedBefore }
    val alreadyPresent = requirements.filter { normalizeName(it.packageName) in installedBefore }

    if (alreadyPresent.isNotEmpty()) {
      onProgress(
        "✓ مكتبات متوفرة مسبقاً: " +
          alreadyPresent.joinToString(", ") { it.packageName }
      )
    }

    val customIndexes = detectCustomIndexUrls(botDir)
    for (req in missing) {
      onProgress("⬇ تم اكتشاف مكتبة غير مثبتة (${req.packageName}) من ${req.sources.joinToString()} — جارٍ البحث والتثبيت التلقائي من جميع المستودعات...")
      val result = packageManager.installPackage(
        rawSpec = req.installSpec,
        upgrade = false,
        extraIndexUrls = customIndexes
      ) { stepMsg, _ ->
        onProgress("   • $stepMsg")
      }
      when (result) {
        is PackageInstallResult.Success -> {
          onProgress("✅ تم تثبيت ${result.packageName} (${result.version}) تلقائياً.")
          appendLog(
            botDir = botDir,
            entry = BotDependencyLogEntry(
              id = UUID.randomUUID().toString(),
              timestamp = System.currentTimeMillis(),
              packageName = result.packageName,
              importName = req.importName,
              status = BotDependencyStatus.AUTO_INSTALLED,
              version = result.version,
              source = req.sources.joinToString(", "),
              message = "تم التعرف على المكتبة في الكود وتثبيتها تلقائياً (${result.version})"
            )
          )
        }
        is PackageInstallResult.AndroidLimitation -> {
          onProgress("⚠️ تعذر التثبيت التلقائي لـ ${result.packageName}: ${result.reason}")
          appendLog(
            botDir = botDir,
            entry = BotDependencyLogEntry(
              id = UUID.randomUUID().toString(),
              timestamp = System.currentTimeMillis(),
              packageName = result.packageName,
              importName = req.importName,
              status = BotDependencyStatus.INCOMPATIBLE,
              source = req.sources.joinToString(", "),
              message = "${result.reason} (${result.alternative})"
            )
          )
        }
        is PackageInstallResult.Failure -> {
          onProgress("❌ فشل تثبيت ${result.packageName}: ${result.error}")
          appendLog(
            botDir = botDir,
            entry = BotDependencyLogEntry(
              id = UUID.randomUUID().toString(),
              timestamp = System.currentTimeMillis(),
              packageName = result.packageName,
              importName = req.importName,
              status = BotDependencyStatus.FAILED,
              source = req.sources.joinToString(", "),
              message = result.error
            )
          )
        }
      }
    }

    // Record snapshot for newly detected already-installed packages if not logged yet
    val existingLogs = readLogs(botDir)
    val loggedNames = existingLogs.map { normalizeName(it.packageName) }.toSet()
    for (req in alreadyPresent) {
      val norm = normalizeName(req.packageName)
      if (norm !in loggedNames) {
        val pkg = installedBefore[norm]
        appendLog(
          botDir = botDir,
          entry = BotDependencyLogEntry(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            packageName = pkg?.name ?: req.packageName,
            importName = req.importName,
            status = BotDependencyStatus.INSTALLED,
            version = pkg?.version.orEmpty(),
            source = req.sources.joinToString(", "),
            message = "تم التحقق من توفر المكتبة في البيئة المركزية"
          )
        )
      }
    }

    scanBotDependencies(botId, botDir)
  }

  suspend fun clearBotLogs(botDir: File) = withContext(Dispatchers.IO) {
    val logFile = File(botDir, LOG_FILENAME)
    if (logFile.exists()) logFile.delete()
  }

  private fun readLogs(botDir: File): List<BotDependencyLogEntry> {
    val file = File(botDir, LOG_FILENAME)
    if (!file.exists()) return emptyList()
    return runCatching {
      val arr = JSONArray(file.readText(Charsets.UTF_8))
      (0 until arr.length()).mapNotNull { idx ->
        val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
        val statusStr = obj.optString("status", BotDependencyStatus.INSTALLED.name)
        val status = runCatching { BotDependencyStatus.valueOf(statusStr) }
          .getOrDefault(BotDependencyStatus.INSTALLED)
        BotDependencyLogEntry(
          id = obj.optString("id", UUID.randomUUID().toString()),
          timestamp = obj.optLong("timestamp", 0L),
          packageName = obj.optString("packageName"),
          importName = obj.optString("importName"),
          status = status,
          version = obj.optString("version"),
          source = obj.optString("source"),
          message = obj.optString("message")
        )
      }
    }.getOrDefault(emptyList())
  }

  private fun appendLog(botDir: File, entry: BotDependencyLogEntry) {
    if (!botDir.exists()) botDir.mkdirs()
    val file = File(botDir, LOG_FILENAME)
    val existing = runCatching {
      if (file.exists()) JSONArray(file.readText(Charsets.UTF_8)) else JSONArray()
    }.getOrDefault(JSONArray())

    val updated = JSONArray()
    updated.put(
      JSONObject().apply {
        put("id", entry.id)
        put("timestamp", entry.timestamp)
        put("packageName", entry.packageName)
        put("importName", entry.importName)
        put("status", entry.status.name)
        put("version", entry.version)
        put("source", entry.source)
        put("message", entry.message)
      }
    )
    for (i in 0 until minOf(existing.length(), 150)) {
      updated.put(existing.get(i))
    }
    file.writeText(updated.toString(2), Charsets.UTF_8)
  }
}
