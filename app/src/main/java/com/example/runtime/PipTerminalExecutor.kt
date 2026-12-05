package com.example.runtime

import android.os.Build
import com.example.data.model.PackageInstallResult
import com.example.data.model.PipTerminalLine
import com.example.data.model.TerminalLineKind
import com.example.data.storage.BotFileManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

class PipTerminalExecutor(
  private val packageManager: PythonPackageManager,
  private val engine: PythonExecutionEngine,
  private val fileManager: BotFileManager
) {

  suspend fun executeCommand(
    rawCommand: String,
    onLine: (PipTerminalLine) -> Unit
  ) = withContext(Dispatchers.IO) {
    val trimmed = rawCommand.trim()
    if (trimmed.isEmpty()) return@withContext

    onLine(PipTerminalLine("$ $trimmed", TerminalLineKind.COMMAND))

    val tokens = tokenizeCommand(trimmed)
    if (tokens.isEmpty()) return@withContext

    when (tokens[0].lowercase()) {
      "help", "?" -> {
        onLine(
          PipTerminalLine(
            """
            |Available commands (connected to Real Chaquopy Python 3.11 & Global Environment):
            |  pip install <pkg|url|git+url>              Install from PyPI, Native Repo, Custom Repos, GitHub, or Wheel
            |  pip install -U --force-reinstall <pkg>     Upgrade or force-reinstall package
            |  pip install --no-deps <pkg>                Install package without resolving dependencies
            |  pip install -i <url> <pkg>                 Install from a specific PEP 503 / PyPI index URL
            |  pip install --extra-index-url <url> <pkg>  Search additional custom index URL
            |  pip install -r <requirements>              Install from bot requirements.txt
            |  pip uninstall [-y] [-f] <pkg...>           Remove package from shared environment
            |  pip list [--outdated]                      List installed packages (or outdated only)
            |  pip freeze                                 Output installed packages in requirements format
            |  pip show <pkg>                             Show detailed metadata, ABI & source repo
            |  pip check                                  Verify dependencies & environment health
            |  pip --version                              Show pip & Python 3.11 path
            |  python --version                           Show embedded CPython version
            |  python -c "<code>"                         Execute Python code in shared environment
            |  python -m pip <args...>                    Run pip module via Python
            |  python -m <module> [args...]               Run any installed Python module as __main__
            |  python <script.py> [args...]               Run a bot .py script file with sys.argv
            |  which <python|pip> | pwd | ls | cat | env  Termux-style workspace & environment helpers
            |  clear                                      Clear terminal output
            """.trimMargin(),
            TerminalLineKind.STDOUT
          )
        )
      }

      "python", "python3" -> handlePythonCommand(tokens.drop(1), onLine)
      "pip", "pip3" -> handlePipCommand(tokens.drop(1), onLine)
      "which" -> handleWhich(tokens.drop(1), onLine)
      "pwd" -> onLine(PipTerminalLine(fileManager.botsRootDir.absolutePath, TerminalLineKind.STDOUT))
      "ls" -> handleLs(tokens.drop(1), onLine)
      "cat" -> handleCat(tokens.drop(1), onLine)
      "env" -> handleEnv(onLine)
      else -> {
        onLine(
          PipTerminalLine(
            "Unknown command '${tokens[0]}'. Type 'help' to see supported commands.",
            TerminalLineKind.ERROR
          )
        )
      }
    }
  }

  private fun createStreamCallback(onLine: (PipTerminalLine) -> Unit): BotOutputCallback =
    object : BotOutputCallback {
      override fun onStdout(text: String) {
        text.trimEnd('\n').lines().forEach {
          onLine(PipTerminalLine(it, TerminalLineKind.STDOUT))
        }
      }

      override fun onStderr(text: String) {
        text.trimEnd('\n').lines().forEach {
          onLine(PipTerminalLine(it, TerminalLineKind.ERROR))
        }
      }
    }

  private suspend fun handlePythonCommand(
    args: List<String>,
    onLine: (PipTerminalLine) -> Unit
  ) {
    if (args.isEmpty() || args[0] == "--version" || args[0] == "-V") {
      val ver = runCatching { engine.getPythonVersion() }.getOrElse { "3.11" }
      onLine(PipTerminalLine("Python $ver (Chaquopy CPython Android)", TerminalLineKind.SUCCESS))
      return
    }

    if (args[0] == "-c") {
      if (args.size < 2) {
        onLine(PipTerminalLine("Argument expected for the -c option", TerminalLineKind.ERROR))
        return
      }
      val code = args.drop(1).joinToString(" ")
      val cb = createStreamCallback(onLine)
      val codeRes = runCatching {
        engine.executeSnippet(code, fileManager.globalSitePackagesDir, cb)
      }.getOrElse {
        onLine(PipTerminalLine("Error: ${it.message}", TerminalLineKind.ERROR))
        1
      }
      if (codeRes == 0) {
        onLine(PipTerminalLine("[exit 0]", TerminalLineKind.SUCCESS))
      } else {
        onLine(PipTerminalLine("[exit $codeRes]", TerminalLineKind.ERROR))
      }
      return
    }

    if (args[0] == "-m") {
      val modName = args.getOrNull(1)
      if (modName.isNullOrBlank()) {
        onLine(PipTerminalLine("Argument expected for the -m option", TerminalLineKind.ERROR))
        return
      }
      val modArgs = args.drop(2)
      if (modName.equals("pip", ignoreCase = true) || modName.equals("pip3", ignoreCase = true)) {
        handlePipCommand(modArgs, onLine)
        return
      }
      val cb = createStreamCallback(onLine)
      val exit = runCatching {
        engine.executeModule(
          moduleName = modName,
          argsJson = JSONArray(modArgs).toString(),
          workingDir = fileManager.botsRootDir,
          extraPackagesDir = fileManager.globalSitePackagesDir,
          callback = cb
        )
      }.getOrElse {
        onLine(PipTerminalLine("Error: ${it.message}", TerminalLineKind.ERROR))
        1
      }
      if (exit == 0) {
        onLine(PipTerminalLine("[exit 0]", TerminalLineKind.SUCCESS))
      } else {
        onLine(PipTerminalLine("[exit $exit]", TerminalLineKind.ERROR))
      }
      return
    }

    val scriptArg = args[0]
    val scriptArgs = args.drop(1)
    val scriptFile = resolveWorkspaceFile(scriptArg)
    if (scriptFile == null || !scriptFile.exists() || !scriptFile.isFile) {
      onLine(
        PipTerminalLine(
          "python: can't open file '$scriptArg': [Errno 2] No such file or directory",
          TerminalLineKind.ERROR
        )
      )
      return
    }

    val cb = createStreamCallback(onLine)
    val exit = runCatching {
      engine.executeScriptFile(
        scriptFile = scriptFile,
        argsJson = JSONArray(scriptArgs).toString(),
        workingDir = scriptFile.parentFile ?: fileManager.botsRootDir,
        extraPackagesDir = fileManager.globalSitePackagesDir,
        callback = cb
      )
    }.getOrElse {
      onLine(PipTerminalLine("Error: ${it.message}", TerminalLineKind.ERROR))
      1
    }
    if (exit == 0) {
      onLine(PipTerminalLine("[exit 0]", TerminalLineKind.SUCCESS))
    } else {
      onLine(PipTerminalLine("[exit $exit]", TerminalLineKind.ERROR))
    }
  }

  private suspend fun handlePipCommand(
    args: List<String>,
    onLine: (PipTerminalLine) -> Unit
  ) {
    if (args.isEmpty()) {
      onLine(PipTerminalLine("Usage: pip <install|uninstall|list|show|freeze|check|--version>", TerminalLineKind.WARNING))
      return
    }

    when (args[0].lowercase()) {
      "--version", "-v" -> {
        val pyVer = runCatching { engine.getPythonVersion() }.getOrElse { "3.11" }
        onLine(
          PipTerminalLine(
            "pip 24.3.1 from ${fileManager.globalSitePackagesDir.absolutePath} (python $pyVer)",
            TerminalLineKind.SUCCESS
          )
        )
      }

      "list" -> {
        val outdatedOnly = args.drop(1).any { it == "--outdated" || it == "-o" }
        if (outdatedOnly) {
          onLine(PipTerminalLine("Checking PyPI for outdated packages...", TerminalLineKind.STDOUT))
          packageManager.checkForUpdates()
        }
        val allPkgs = packageManager.listInstalledPackages()
        val pkgs = if (outdatedOnly) allPkgs.filter { it.hasUpdate } else allPkgs
        if (pkgs.isEmpty()) {
          val msg = if (outdatedOnly) "All installed packages are up to date." else "No packages installed."
          onLine(PipTerminalLine(msg, TerminalLineKind.SUCCESS))
          return
        }
        onLine(PipTerminalLine("Package                    Version        Scope", TerminalLineKind.STDOUT))
        onLine(PipTerminalLine("-------------------------- -------------- ---------------", TerminalLineKind.STDOUT))
        for (p in pkgs) {
          val scope = when {
            outdatedOnly && p.latestVersion != null -> "latest: ${p.latestVersion}"
            p.isNative && p.targetAbi != null -> "native(${p.targetAbi})"
            !p.sourceRepo.isNullOrBlank() && p.sourceRepo != "PyPI" && p.sourceRepo != "PyPI الرسمي" -> "repo(${p.sourceRepo})"
            p.isUserInstalled -> "global-central"
            else -> "bundled-core"
          }
          val row = "${p.name.padEnd(26)} ${p.version.padEnd(14)} $scope"
          onLine(PipTerminalLine(row, TerminalLineKind.STDOUT))
        }
        onLine(PipTerminalLine("Total: ${pkgs.size} packages", TerminalLineKind.SUCCESS))
      }

      "freeze" -> {
        val pkgs = packageManager.listInstalledPackages()
        val lines = pkgs.map { "${it.name}==${it.version}" }
        if (lines.isEmpty()) {
          onLine(PipTerminalLine("# No packages installed", TerminalLineKind.WARNING))
        } else {
          lines.forEach { onLine(PipTerminalLine(it, TerminalLineKind.STDOUT)) }
        }
      }

      "show" -> {
        val pkgName = args.getOrNull(1)
        if (pkgName.isNullOrBlank()) {
          onLine(PipTerminalLine("ERROR: Please provide a package name: pip show <package>", TerminalLineKind.ERROR))
          return
        }
        val pkg = packageManager.getPackageDetails(pkgName)
        if (pkg == null) {
          onLine(PipTerminalLine("WARNING: Package(s) not found: $pkgName", TerminalLineKind.WARNING))
          return
        }
        val location = if (pkg.isUserInstalled) fileManager.globalSitePackagesDir.absolutePath else "Chaquopy APK Core"
        onLine(PipTerminalLine("Name: ${pkg.name}", TerminalLineKind.STDOUT))
        onLine(PipTerminalLine("Version: ${pkg.version}", TerminalLineKind.STDOUT))
        onLine(PipTerminalLine("Summary: ${pkg.summary.ifBlank { "-" }}", TerminalLineKind.STDOUT))
        onLine(PipTerminalLine("Location: $location", TerminalLineKind.STDOUT))
        if (!pkg.sourceRepo.isNullOrBlank()) {
          onLine(PipTerminalLine("Source: ${pkg.sourceRepo}", TerminalLineKind.STDOUT))
        }
        if (pkg.isNative && pkg.targetAbi != null) {
          onLine(PipTerminalLine("Android-ABI: ${pkg.targetAbi}", TerminalLineKind.STDOUT))
        }
        if (!pkg.sha256.isNullOrBlank()) {
          onLine(PipTerminalLine("SHA-256: ${pkg.sha256}", TerminalLineKind.STDOUT))
        }
        onLine(
          PipTerminalLine(
            "Requires: ${pkg.dependencies.joinToString(", ").ifBlank { "None" }}",
            TerminalLineKind.STDOUT
          )
        )
        if (pkg.hasUpdate && pkg.latestVersion != null) {
          onLine(PipTerminalLine("Update available: ${pkg.latestVersion}", TerminalLineKind.WARNING))
        }
      }

      "check" -> {
        val info = packageManager.getEnvironmentInfo()
        if (info.conflicts.isEmpty()) {
          onLine(PipTerminalLine("No broken requirements found.", TerminalLineKind.SUCCESS))
        } else {
          info.conflicts.forEach { onLine(PipTerminalLine(it, TerminalLineKind.ERROR)) }
        }
      }

      "install" -> {
        val rest = args.drop(1)
        if (rest.isEmpty()) {
          onLine(PipTerminalLine("ERROR: You must give at least one requirement to install.", TerminalLineKind.ERROR))
          return
        }
        var upgrade = false
        var noDeps = false
        var forceReinstall = false
        var reqFilePath: String? = null
        var indexUrl: String? = null
        val extraIndexUrls = mutableListOf<String>()
        val specs = mutableListOf<String>()
        var i = 0
        while (i < rest.size) {
          val tok = rest[i]
          when {
            tok == "-U" || tok == "--upgrade" -> upgrade = true
            tok == "--no-deps" -> noDeps = true
            tok == "--force-reinstall" -> forceReinstall = true
            tok == "-r" || tok == "--requirement" -> {
              reqFilePath = rest.getOrNull(i + 1)
              i++
            }
            tok == "-i" || tok == "--index-url" -> {
              indexUrl = rest.getOrNull(i + 1)
              i++
            }
            tok.startsWith("--index-url=") -> indexUrl = tok.substringAfter('=')
            tok.startsWith("-i=") -> indexUrl = tok.substringAfter('=')
            tok == "--extra-index-url" || tok == "--find-links" || tok == "-f" -> {
              rest.getOrNull(i + 1)?.let { extraIndexUrls.add(it) }
              i++
            }
            tok.startsWith("--extra-index-url=") -> extraIndexUrls.add(tok.substringAfter('='))
            tok.startsWith("--find-links=") -> extraIndexUrls.add(tok.substringAfter('='))
            tok == "--trusted-host" -> i++
            tok.startsWith("-") -> Unit
            else -> specs.add(tok)
          }
          i++
        }

        if (reqFilePath != null) {
          val file = resolveWorkspaceFile(reqFilePath)
          if (file == null || !file.exists()) {
            onLine(PipTerminalLine("ERROR: Could not find requirements file: $reqFilePath", TerminalLineKind.ERROR))
            return
          }
          onLine(PipTerminalLine("Reading requirements from ${file.absolutePath}...", TerminalLineKind.STDOUT))
          val results = packageManager.installRequirementsTxt(
            content = file.readText(),
            indexUrl = indexUrl,
            extraIndexUrls = extraIndexUrls
          ) { msg, _ ->
            onLine(PipTerminalLine("  $msg", TerminalLineKind.STDOUT))
          }
          results.forEach { emitInstallResult(it, onLine) }
          return
        }

        if (specs.isEmpty()) {
          onLine(PipTerminalLine("ERROR: No package specified.", TerminalLineKind.ERROR))
          return
        }

        for (rawSpec in specs) {
          val resolvedSpec = resolveLocalArchiveSpecIfPresent(rawSpec)
          onLine(PipTerminalLine("Collecting $rawSpec...", TerminalLineKind.STDOUT))
          val result = packageManager.installPackage(
            rawSpec = resolvedSpec,
            upgrade = upgrade,
            noDeps = noDeps,
            forceReinstall = forceReinstall,
            indexUrl = indexUrl,
            extraIndexUrls = extraIndexUrls
          ) { msg, _ ->
            onLine(PipTerminalLine("  $msg", TerminalLineKind.STDOUT))
          }
          emitInstallResult(result, onLine)
        }
      }

      "uninstall" -> {
        val rawArgs = args.drop(1)
        val force = rawArgs.any { it == "--force" || it == "-f" }
        val specs = rawArgs.filter { !it.startsWith("-") }
        if (specs.isEmpty()) {
          onLine(PipTerminalLine("ERROR: You must give at least one requirement to uninstall.", TerminalLineKind.ERROR))
          return
        }
        for (spec in specs) {
          val (ok, msg) = packageManager.uninstallPackage(spec, force = force)
          onLine(PipTerminalLine(msg, if (ok) TerminalLineKind.SUCCESS else TerminalLineKind.ERROR))
        }
      }

      else -> {
        onLine(PipTerminalLine("ERROR: unknown pip subcommand '${args[0]}'", TerminalLineKind.ERROR))
      }
    }
  }

  private fun handleWhich(args: List<String>, onLine: (PipTerminalLine) -> Unit) {
    val target = args.firstOrNull()?.lowercase()
    if (target.isNullOrBlank()) {
      onLine(PipTerminalLine("Usage: which <command>", TerminalLineKind.WARNING))
      return
    }
    when (target) {
      "python", "python3" -> {
        onLine(
          PipTerminalLine(
            "${fileManager.globalSitePackagesDir.parentFile?.absolutePath ?: ""}/chaquopy/bin/python3.11 (Chaquopy Embedded)",
            TerminalLineKind.SUCCESS
          )
        )
      }
      "pip", "pip3" -> {
        onLine(
          PipTerminalLine(
            "${fileManager.globalSitePackagesDir.absolutePath}/pip (Bot Factory Central pip)",
            TerminalLineKind.SUCCESS
          )
        )
      }
      else -> onLine(PipTerminalLine("$target not found", TerminalLineKind.ERROR))
    }
  }

  private fun handleLs(args: List<String>, onLine: (PipTerminalLine) -> Unit) {
    val arg = args.firstOrNull { !it.startsWith("-") }
    val targetDir = when {
      arg.isNullOrBlank() -> fileManager.botsRootDir
      arg == "site-packages" || arg == "packages" -> fileManager.globalSitePackagesDir
      arg == "cache" -> fileManager.wheelCacheDir
      else -> resolveWorkspaceFile(arg)
    }
    if (targetDir == null || !targetDir.exists()) {
      onLine(PipTerminalLine("ls: cannot access '${arg ?: "."}': No such file or directory", TerminalLineKind.ERROR))
      return
    }
    if (targetDir.isFile) {
      onLine(PipTerminalLine(targetDir.name, TerminalLineKind.STDOUT))
      return
    }
    val children = targetDir.listFiles()?.sortedBy { it.name.lowercase() }.orEmpty()
    if (children.isEmpty()) {
      onLine(PipTerminalLine("(empty directory)", TerminalLineKind.WARNING))
      return
    }
    children.take(100).forEach { f ->
      val suffix = if (f.isDirectory) "/" else "  (${f.length()} B)"
      onLine(PipTerminalLine("${f.name}$suffix", TerminalLineKind.STDOUT))
    }
    if (children.size > 100) {
      onLine(PipTerminalLine("... (${children.size - 100} more entries)", TerminalLineKind.WARNING))
    }
  }

  private fun handleCat(args: List<String>, onLine: (PipTerminalLine) -> Unit) {
    val pathArg = args.firstOrNull()
    if (pathArg.isNullOrBlank()) {
      onLine(PipTerminalLine("Usage: cat <file>", TerminalLineKind.WARNING))
      return
    }
    val file = resolveWorkspaceFile(pathArg)
    if (file == null || !file.exists() || !file.isFile) {
      onLine(PipTerminalLine("cat: $pathArg: No such file", TerminalLineKind.ERROR))
      return
    }
    if (file.length() > 32 * 1024) {
      onLine(PipTerminalLine("cat: $pathArg truncated to first 32 KB:", TerminalLineKind.WARNING))
      val bytes = ByteArray(32 * 1024)
      file.inputStream().use { it.read(bytes) }
      String(bytes, Charsets.UTF_8).lines().forEach { onLine(PipTerminalLine(it, TerminalLineKind.STDOUT)) }
      return
    }
    file.readText(Charsets.UTF_8).lines().forEach {
      onLine(PipTerminalLine(it, TerminalLineKind.STDOUT))
    }
  }

  private suspend fun handleEnv(onLine: (PipTerminalLine) -> Unit) {
    val pyVer = runCatching { engine.getPythonVersion() }.getOrElse { "3.11" }
    val abi = Build.SUPPORTED_ABIS?.firstOrNull() ?: "arm64-v8a"
    val lines = listOf(
      "PYTHON_VERSION=$pyVer",
      "ANDROID_API=${Build.VERSION.SDK_INT}",
      "ANDROID_ABI=$abi",
      "HOME=${fileManager.botsRootDir.absolutePath}",
      "PYTHON_SITE_PACKAGES=${fileManager.globalSitePackagesDir.absolutePath}",
      "PYTHONPATH=${fileManager.globalSitePackagesDir.absolutePath}",
      "WHEEL_CACHE=${fileManager.wheelCacheDir.absolutePath}",
      "MPLBACKEND=Agg",
      "PYTHONIOENCODING=utf-8"
    )
    lines.forEach { onLine(PipTerminalLine(it, TerminalLineKind.STDOUT)) }
  }

  private fun emitInstallResult(
    result: PackageInstallResult,
    onLine: (PipTerminalLine) -> Unit
  ) {
    when (result) {
      is PackageInstallResult.Success -> {
        onLine(PipTerminalLine("Successfully installed ${result.packageName} (${result.version})", TerminalLineKind.SUCCESS))
        if (result.details.isNotBlank()) {
          onLine(PipTerminalLine(result.details, TerminalLineKind.STDOUT))
        }
      }
      is PackageInstallResult.AndroidLimitation -> {
        onLine(PipTerminalLine("COMPATIBILITY BLOCKED: ${result.packageName}", TerminalLineKind.WARNING))
        onLine(PipTerminalLine("Reason: ${result.reason}", TerminalLineKind.ERROR))
        onLine(PipTerminalLine("Solution: ${result.alternative}", TerminalLineKind.STDOUT))
      }
      is PackageInstallResult.Failure -> {
        onLine(PipTerminalLine("ERROR [${result.packageName}]: ${result.error}", TerminalLineKind.ERROR))
      }
    }
  }

  private fun resolveLocalArchiveSpecIfPresent(rawSpec: String): String {
    val lower = rawSpec.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("git+")) {
      return rawSpec
    }
    if (lower.endsWith(".whl") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz") || lower.endsWith(".zip")) {
      val resolved = resolveWorkspaceFile(rawSpec)
      if (resolved != null && resolved.exists()) {
        return resolved.absolutePath
      }
    }
    return rawSpec
  }

  private fun resolveWorkspaceFile(pathArg: String): File? {
    val direct = File(pathArg)
    if (direct.isAbsolute && direct.exists()) return direct
    val fromBots = File(fileManager.botsRootDir, pathArg)
    if (fromBots.exists()) return fromBots
    val fromCache = File(fileManager.wheelCacheDir, pathArg)
    if (fromCache.exists()) return fromCache
    return fileManager.botsRootDir.walkTopDown().firstOrNull {
      it.isFile && it.name == pathArg
    }
  }

  private fun tokenizeCommand(input: String): List<String> {
    val tokens = mutableListOf<String>()
    val sb = StringBuilder()
    var quote: Char? = null
    for (ch in input) {
      when {
        quote != null -> {
          if (ch == quote) quote = null else sb.append(ch)
        }
        ch == '"' || ch == '\'' -> quote = ch
        ch.isWhitespace() -> {
          if (sb.isNotEmpty()) {
            tokens.add(sb.toString())
            sb.clear()
          }
        }
        else -> sb.append(ch)
      }
    }
    if (sb.isNotEmpty()) tokens.add(sb.toString())
    return tokens
  }
}
