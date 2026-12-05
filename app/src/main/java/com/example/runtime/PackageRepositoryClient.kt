package com.example.runtime

import com.example.data.model.CompatibilityStatus
import com.example.data.model.CustomPackageRepository
import com.example.data.model.PackageCompatibilityReport
import com.example.data.model.PackageRepoType
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.util.UUID
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class ParsedPackageTarget(
  val packageName: String,
  val requestedVersion: String?,
  val directUrl: String? = null,
  val gitRef: String? = null,
  val localFile: File? = null
)

class PackageRepositoryClient(
  private val httpClient: OkHttpClient,
  private val reposConfigFile: File
) {

  companion object {
    val DEFAULT_REPOSITORIES = listOf(
      CustomPackageRepository(
        id = "pypi_official",
        name = "PyPI الرسمي",
        url = "https://pypi.org/pypi",
        type = PackageRepoType.PYPI_JSON,
        enabled = true,
        isBuiltIn = true
      ),
      CustomPackageRepository(
        id = "test_pypi",
        name = "TestPyPI",
        url = "https://test.pypi.org/simple",
        type = PackageRepoType.SIMPLE_INDEX,
        enabled = true,
        isBuiltIn = true
      ),
      CustomPackageRepository(
        id = "tsinghua_mirror",
        name = "مرآة PyPI (Tsinghua)",
        url = "https://pypi.tuna.tsinghua.edu.cn/simple",
        type = PackageRepoType.SIMPLE_INDEX,
        enabled = true,
        isBuiltIn = true
      ),
      CustomPackageRepository(
        id = "aliyun_mirror",
        name = "مرآة PyPI (Aliyun)",
        url = "https://mirrors.aliyun.com/pypi/simple",
        type = PackageRepoType.SIMPLE_INDEX,
        enabled = true,
        isBuiltIn = true
      ),
      CustomPackageRepository(
        id = "chaquopy_repo",
        name = "مستودع Chaquopy",
        url = "https://chaquo.com/pypi-13.1",
        type = PackageRepoType.CHAQUOPY,
        enabled = true,
        isBuiltIn = true
      ),
      CustomPackageRepository(
        id = "github_auto",
        name = "بحث GitHub التلقائي",
        url = "https://api.github.com",
        type = PackageRepoType.GITHUB_SEARCH,
        enabled = true,
        isBuiltIn = true
      )
    )
  }

  fun listRepositories(): List<CustomPackageRepository> {
    if (!reposConfigFile.exists()) return DEFAULT_REPOSITORIES
    val saved = runCatching {
      val arr = JSONArray(reposConfigFile.readText(Charsets.UTF_8))
      (0 until arr.length()).mapNotNull { idx ->
        val o = arr.optJSONObject(idx) ?: return@mapNotNull null
        val type = runCatching { PackageRepoType.valueOf(o.optString("type")) }
          .getOrDefault(PackageRepoType.SIMPLE_INDEX)
        CustomPackageRepository(
          id = o.optString("id", UUID.randomUUID().toString()),
          name = o.optString("name", "Custom Repo"),
          url = o.optString("url"),
          type = type,
          enabled = o.optBoolean("enabled", true),
          isBuiltIn = o.optBoolean("isBuiltIn", false)
        )
      }.filter { it.url.isNotBlank() }
    }.getOrNull().orEmpty()

    if (saved.isEmpty()) return DEFAULT_REPOSITORIES
    // Ensure any newly added built-in repos are present while preserving user toggles & custom repos
    val byId = saved.associateBy { it.id }
    val customOnly = saved.filter { !it.isBuiltIn }
    val builtIns = DEFAULT_REPOSITORIES.map { def -> byId[def.id] ?: def }
    // Priority: PyPI first, then user's custom repos, then fallback built-ins
    val pypi = builtIns.filter { it.id == "pypi_official" }
    val fallbacks = builtIns.filter { it.id != "pypi_official" }
    return pypi + customOnly + fallbacks
  }

  private fun saveRepositories(list: List<CustomPackageRepository>) {
    reposConfigFile.parentFile?.mkdirs()
    val arr = JSONArray()
    list.forEach { repo ->
      arr.put(
        JSONObject().apply {
          put("id", repo.id)
          put("name", repo.name)
          put("url", repo.url)
          put("type", repo.type.name)
          put("enabled", repo.enabled)
          put("isBuiltIn", repo.isBuiltIn)
        }
      )
    }
    reposConfigFile.writeText(arr.toString(2), Charsets.UTF_8)
  }

  fun addCustomRepository(name: String, rawUrl: String, type: PackageRepoType? = null): CustomPackageRepository {
    val cleanUrl = rawUrl.trim().trimEnd('/')
    val detectedType = type ?: inferRepoType(cleanUrl)
    val displayName = name.trim().ifBlank {
      runCatching { URI(cleanUrl).host ?: cleanUrl }.getOrDefault(cleanUrl)
    }
    val entry = CustomPackageRepository(
      id = "custom_${UUID.randomUUID().toString().take(8)}",
      name = displayName,
      url = cleanUrl,
      type = detectedType,
      enabled = true,
      isBuiltIn = false
    )
    val current = listRepositories().filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
    saveRepositories(current + entry)
    return entry
  }

  fun toggleRepository(repoId: String, enabled: Boolean) {
    val updated = listRepositories().map { if (it.id == repoId) it.copy(enabled = enabled) else it }
    saveRepositories(updated)
  }

  fun removeRepository(repoId: String) {
    val updated = listRepositories().filterNot { it.id == repoId && !it.isBuiltIn }
    saveRepositories(updated)
  }

  fun inferRepoType(url: String): PackageRepoType {
    val lower = url.lowercase()
    return when {
      lower.contains("chaquo.com") -> PackageRepoType.CHAQUOPY
      lower.endsWith("/pypi") -> PackageRepoType.PYPI_JSON
      else -> PackageRepoType.SIMPLE_INDEX
    }
  }

  fun parsePackageTarget(raw: String): ParsedPackageTarget? {
    var trimmed = raw.trim().substringBefore(';').trim()
    if (trimmed.isBlank()) return null

    // Handle pasted "pip install <pkg>" or "python -m pip install <pkg>"
    val pipMatch = Regex("""^(?:python3?\s+-m\s+)?pip3?\s+install\s+(.+)$""", RegexOption.IGNORE_CASE).find(trimmed)
    if (pipMatch != null) {
      val tokens = pipMatch.groupValues[1].trim().split(Regex("\\s+")).filter { it.isNotBlank() }
      val nonFlag = tokens.firstOrNull { !it.startsWith("-") }
      if (nonFlag.isNullOrBlank()) return null
      trimmed = nonFlag
    }

    // Handle pasted "from pkg import ..." or "import pkg"
    val fromMatch = Regex("""^from\s+([A-Za-z0-9_.]+)\s+import\b""").find(trimmed)
    if (fromMatch != null) {
      val root = fromMatch.groupValues[1].substringBefore('.')
      if (BotDependencyResolver.isStandardOrIgnoredModule(root)) return null
      return ParsedPackageTarget(packageName = BotDependencyResolver.mapImportToPyPi(root), requestedVersion = null)
    }
    val impMatch = Regex("""^import\s+([A-Za-z0-9_.,\s]+)$""").find(trimmed)
    if (impMatch != null) {
      val firstMod = impMatch.groupValues[1].split(',').firstOrNull()
        ?.trim()?.substringBefore(" as ")?.trim()?.substringBefore('.')?.trim()
        ?: return null
      if (firstMod.isBlank() || BotDependencyResolver.isStandardOrIgnoredModule(firstMod)) return null
      return ParsedPackageTarget(packageName = BotDependencyResolver.mapImportToPyPi(firstMod), requestedVersion = null)
    }

    // 1. PEP 508 direct URL: "mypkg @ https://..."
    if (" @ " in trimmed) {
      val parts = trimmed.split(" @ ", limit = 2)
      val pkg = parts[0].trim().substringBefore('[')
      val urlPart = parts[1].trim()
      if (pkg.isNotBlank() && urlPart.isNotBlank()) {
        return parseUrlOrGitTarget(urlPart, explicitPkgName = pkg)
      }
    }

    // 2. Local file path
    if (trimmed.startsWith("/") || trimmed.startsWith("file://")) {
      val path = if (trimmed.startsWith("file://")) trimmed.removePrefix("file://") else trimmed
      val f = File(path)
      val nameHint = derivePackageNameFromFilename(f.name)
      return ParsedPackageTarget(
        packageName = nameHint,
        requestedVersion = null,
        localFile = f
      )
    }

    // 3. URL / git+ / github:
    if (trimmed.startsWith("http://", ignoreCase = true) ||
      trimmed.startsWith("https://", ignoreCase = true) ||
      trimmed.startsWith("git+", ignoreCase = true) ||
      trimmed.startsWith("github:", ignoreCase = true)
    ) {
      return parseUrlOrGitTarget(trimmed, explicitPkgName = null)
    }

    // 4. Shorthand GitHub owner/repo (no spaces or version operators)
    if (Regex("""^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+(@[A-Za-z0-9._/-]+)?$""").matches(trimmed)) {
      val url = "https://github.com/$trimmed"
      return parseUrlOrGitTarget(url, explicitPkgName = null)
    }

    // 5. Standard requirement spec: name[extra]==ver or name>=ver
    return if ("==" in trimmed) {
      val parts = trimmed.split("==", limit = 2)
      val name = parts[0].trim().substringBefore('[').trim()
      val ver = parts[1].trim().takeIf { it.isNotBlank() }
      if (name.matches(Regex("[a-zA-Z0-9._-]+")) && name.lowercase() !in BotDependencyResolver.PYTHON_KEYWORDS_AND_BUILTINS) {
        ParsedPackageTarget(packageName = name, requestedVersion = ver)
      } else null
    } else {
      val name = trimmed.split(Regex("[><=~!\\[\\s]"), limit = 2).first().trim()
      if (name.matches(Regex("[a-zA-Z0-9._-]+")) && name.lowercase() !in BotDependencyResolver.PYTHON_KEYWORDS_AND_BUILTINS) {
        ParsedPackageTarget(packageName = name, requestedVersion = null)
      } else null
    }
  }

  private fun parseUrlOrGitTarget(rawUrl: String, explicitPkgName: String?): ParsedPackageTarget {
    var clean = rawUrl.trim()
    var gitRef: String? = null
    if (clean.startsWith("git+", ignoreCase = true)) {
      clean = clean.substring(4)
    }
    if (clean.startsWith("github:", ignoreCase = true)) {
      clean = "https://github.com/" + clean.substring(7).trimStart('/')
    }
    val atIdx = clean.lastIndexOf('@')
    if (atIdx > clean.indexOf("://") + 3) {
      val candidateRef = clean.substring(atIdx + 1)
      if (!candidateRef.contains('/')) {
        gitRef = candidateRef
        clean = clean.substring(0, atIdx)
      }
    }
    clean = clean.removeSuffix(".git")
    val pkgHint = explicitPkgName?.takeIf { it.isNotBlank() } ?: run {
      val lastSeg = clean.trimEnd('/').substringAfterLast('/').substringBefore('?')
      derivePackageNameFromFilename(lastSeg)
    }
    return ParsedPackageTarget(
      packageName = pkgHint,
      requestedVersion = null,
      directUrl = clean,
      gitRef = gitRef
    )
  }

  private fun derivePackageNameFromFilename(filename: String): String {
    val base = filename.substringBefore('#').substringBefore('?')
    return when {
      base.endsWith(".whl", ignoreCase = true) -> base.substringBefore('-').ifBlank { "wheel-package" }
      base.endsWith(".tar.gz", ignoreCase = true) -> base.removeSuffix(".tar.gz").substringBeforeLast('-').ifBlank { base.removeSuffix(".tar.gz") }
      base.endsWith(".tgz", ignoreCase = true) -> base.removeSuffix(".tgz").substringBeforeLast('-').ifBlank { base.removeSuffix(".tgz") }
      base.endsWith(".zip", ignoreCase = true) -> base.removeSuffix(".zip").substringBeforeLast('-').ifBlank { base.removeSuffix(".zip") }
      else -> base.ifBlank { "custom-package" }
    }
  }

  fun resolveDirectUrlTarget(target: ParsedPackageTarget): PackageCompatibilityReport {
    val url = target.directUrl ?: return PackageCompatibilityReport(
      packageName = target.packageName,
      requestedVersion = null,
      latestVersion = null,
      summary = "",
      status = CompatibilityStatus.NOT_FOUND,
      reason = "رابط الحزمة غير صالح."
    )

    val lower = url.lowercase().substringBefore('?').substringBefore('#')
    // Direct wheel / archive file
    if (lower.endsWith(".whl") || lower.endsWith(".zip") || lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
      val fname = url.substringBefore('?').substringBefore('#').substringAfterLast('/').ifBlank { "${target.packageName}.whl" }
      val isSrc = !lower.endsWith(".whl")
      return PackageCompatibilityReport(
        packageName = target.packageName,
        requestedVersion = null,
        latestVersion = "direct",
        summary = "حزمة مثبتة من رابط مباشر",
        status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
        pureWheelUrl = url,
        pureWheelFilename = fname,
        sourceRepo = "رابط مباشر",
        isSourceArchive = isSrc
      )
    }

    // GitHub repository URL
    val ghMatch = Regex("""https?://github\.com/([^/]+)/([^/?#]+)(?:/tree/([^/?#]+))?""", RegexOption.IGNORE_CASE).find(url)
    if (ghMatch != null) {
      val owner = ghMatch.groupValues[1]
      val repo = ghMatch.groupValues[2].removeSuffix(".git")
      val branchHint = target.gitRef ?: ghMatch.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }
      return resolveGitHubRepo(owner, repo, branchHint)
    }

    // GitLab repository URL
    val glMatch = Regex("""https?://gitlab\.com/(.+?)(?:\.git)?/?$""", RegexOption.IGNORE_CASE).find(url)
    if (glMatch != null) {
      val path = glMatch.groupValues[1].trimEnd('/')
      val repoName = path.substringAfterLast('/')
      val ref = target.gitRef ?: "main"
      val zipUrl = "https://gitlab.com/$path/-/archive/$ref/$repoName-$ref.zip"
      return PackageCompatibilityReport(
        packageName = target.packageName.ifBlank { repoName },
        requestedVersion = null,
        latestVersion = ref,
        summary = "مستودع GitLab ($path)",
        status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
        pureWheelUrl = zipUrl,
        pureWheelFilename = "$repoName-$ref.zip",
        sourceRepo = "GitLab ($path)",
        isSourceArchive = true
      )
    }

    // Codeberg repository URL
    val cbMatch = Regex("""https?://codeberg\.org/([^/]+)/([^/?#]+)""", RegexOption.IGNORE_CASE).find(url)
    if (cbMatch != null) {
      val owner = cbMatch.groupValues[1]
      val repo = cbMatch.groupValues[2].removeSuffix(".git")
      val ref = target.gitRef ?: "main"
      val zipUrl = "https://codeberg.org/$owner/$repo/archive/$ref.zip"
      return PackageCompatibilityReport(
        packageName = target.packageName.ifBlank { repo },
        requestedVersion = null,
        latestVersion = ref,
        summary = "مستودع Codeberg ($owner/$repo)",
        status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
        pureWheelUrl = zipUrl,
        pureWheelFilename = "$repo-$ref.zip",
        sourceRepo = "Codeberg ($owner/$repo)",
        isSourceArchive = true
      )
    }

    // Generic archive / git repository fallback
    val cleanBase = url.trimEnd('/')
    val ref = target.gitRef ?: "main"
    val fallbackZip = "$cleanBase/archive/refs/heads/$ref.zip"
    val name = target.packageName.ifBlank { cleanBase.substringAfterLast('/') }
    return PackageCompatibilityReport(
      packageName = name,
      requestedVersion = null,
      latestVersion = ref,
      summary = "مستودع خارجي مباشر",
      status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
      pureWheelUrl = fallbackZip,
      pureWheelFilename = "$name-$ref.zip",
      sourceRepo = "مستودع خارجي",
      isSourceArchive = true
    )
  }

  fun querySimpleIndex(
    repoName: String,
    baseUrl: String,
    pkgName: String,
    requestedVersion: String?,
    primaryAbi: String
  ): PackageCompatibilityReport? {
    val slug = normalizeSlug(pkgName)
    val cleanBase = baseUrl.trimEnd('/')
    val candidateUrls = buildList {
      when {
        cleanBase.endsWith("/simple", ignoreCase = true) -> add("$cleanBase/$slug/")
        cleanBase.endsWith("/pypi", ignoreCase = true) -> {
          add("$cleanBase/$slug/")
          add("${cleanBase.removeSuffix("/pypi")}/simple/$slug/")
        }
        else -> {
          add("$cleanBase/$slug/")
          add("$cleanBase/simple/$slug/")
        }
      }
    }.distinct()

    for (indexUrl in candidateUrls) {
      val links = fetchSimpleIndexLinks(indexUrl) ?: continue
      if (links.isEmpty()) continue

      val pureWheels = mutableListOf<Pair<String, String>>() // filename to url
      val sourceArchives = mutableListOf<Pair<String, String>>()
      val nativeWheels = mutableListOf<Pair<String, String>>()
      val abiToken = primaryAbi.replace('-', '_')

      for ((filename, resolvedUrl) in links) {
        val lower = filename.lowercase()
        if (requestedVersion != null && !matchesVersionInFilename(filename, requestedVersion)) {
          continue
        }
        when {
          lower.endsWith("-py3-none-any.whl") || lower.endsWith("-py2.py3-none-any.whl") || lower.endsWith("-none-any.whl") -> {
            pureWheels.add(filename to resolvedUrl)
          }
          lower.endsWith(".whl") -> {
            if (lower.contains("android") && lower.contains("cp311") && lower.contains(abiToken)) {
              pureWheels.add(filename to resolvedUrl)
            } else {
              nativeWheels.add(filename to resolvedUrl)
            }
          }
          lower.endsWith(".tar.gz") || lower.endsWith(".tgz") || lower.endsWith(".zip") -> {
            sourceArchives.add(filename to resolvedUrl)
          }
        }
      }

      val bestWheel = pureWheels.lastOrNull()
      if (bestWheel != null) {
        val ver = extractVersionFromArtifactName(bestWheel.first, pkgName) ?: requestedVersion ?: "latest"
        return PackageCompatibilityReport(
          packageName = pkgName,
          requestedVersion = requestedVersion,
          latestVersion = ver,
          summary = "حزمة من $repoName",
          status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
          pureWheelUrl = bestWheel.second,
          pureWheelFilename = bestWheel.first,
          sourceRepo = repoName,
          isSourceArchive = false
        )
      }

      val bestSrc = sourceArchives.lastOrNull()
      if (bestSrc != null && nativeWheels.isEmpty()) {
        val ver = extractVersionFromArtifactName(bestSrc.first, pkgName) ?: requestedVersion ?: "latest"
        return PackageCompatibilityReport(
          packageName = pkgName,
          requestedVersion = requestedVersion,
          latestVersion = ver,
          summary = "أرشيف مصدر Pure-Python من $repoName",
          status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
          pureWheelUrl = bestSrc.second,
          pureWheelFilename = bestSrc.first,
          sourceRepo = repoName,
          isSourceArchive = true
        )
      }

      if (nativeWheels.isNotEmpty()) {
        return PackageCompatibilityReport(
          packageName = pkgName,
          requestedVersion = requestedVersion,
          latestVersion = extractVersionFromArtifactName(nativeWheels.last().first, pkgName),
          summary = "حزمة ثنائية من $repoName",
          status = CompatibilityStatus.INCOMPATIBLE_NATIVE_OR_OS,
          sourceRepo = repoName,
          reason = "تتوفر في $repoName ثنائيات خاصة بالمنصة (${nativeWheels.last().first}) وليست Pure-Python لـ Android $primaryAbi."
        )
      }
    }
    return null
  }

  private fun fetchSimpleIndexLinks(indexUrl: String): List<Pair<String, String>>? {
    return runCatching {
      val req = Request.Builder()
        .url(indexUrl)
        .header("User-Agent", "BotFactory-Android/2.0")
        .header("Accept", "application/vnd.pypi.simple.v1+json, text/html;q=0.9, */*;q=0.8")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val contentType = resp.header("Content-Type").orEmpty().lowercase()
        val body = resp.body?.string() ?: return@use null
        val finalBaseUri = URI(resp.request.url.toString())

        if (contentType.contains("json") || body.trimStart().startsWith("{")) {
          val json = runCatching { JSONObject(body) }.getOrNull()
          val files = json?.optJSONArray("files")
          if (files != null) {
            return@use (0 until files.length()).mapNotNull { idx ->
              val item = files.optJSONObject(idx) ?: return@mapNotNull null
              val fname = item.optString("filename")
              val rawUrl = item.optString("url").substringBefore('#')
              if (fname.isBlank() || rawUrl.isBlank()) null
              else fname to finalBaseUri.resolve(rawUrl).toString()
            }
          }
        }

        // Parse PEP 503 HTML links
        val links = mutableListOf<Pair<String, String>>()
        val anchorRegex = Regex("""<a\s+[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        for (m in anchorRegex.findAll(body)) {
          val rawHref = m.groupValues[1].replace("&amp;", "&").substringBefore('#').trim()
          val text = m.groupValues[2].replace(Regex("<[^>]+>"), "").trim()
          if (rawHref.isBlank()) continue
          val resolved = runCatching { finalBaseUri.resolve(rawHref).toString() }.getOrElse { rawHref }
          val fname = text.ifBlank { resolved.substringBefore('?').substringAfterLast('/') }
          links.add(fname to resolved)
        }
        links
      }
    }.getOrNull()
  }

  fun queryChaquopyPureOrNative(pkgName: String, primaryAbi: String): Pair<String?, String?> {
    val slug = normalizeSlug(pkgName)
    val abiToken = primaryAbi.replace('-', '_')
    return runCatching {
      val req = Request.Builder()
        .url("https://chaquo.com/pypi-13.1/$slug/")
        .header("User-Agent", "BotFactory-Android/2.0")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use (null to null)
        val html = resp.body?.string() ?: return@use (null to null)
        val pureRegex = Regex("""href\s*=\s*["']([^"']*?(?:-py3-none-any|-py2\.py3-none-any)\.whl)["']""", RegexOption.IGNORE_CASE)
        val pureMatch = pureRegex.findAll(html).lastOrNull()?.groupValues?.getOrNull(1)
        val pureFullUrl = pureMatch?.let { runCatching { URI(resp.request.url.toString()).resolve(it).toString() }.getOrNull() }
        val nativeRegex = Regex("""([A-Za-z0-9_.-]+cp311[A-Za-z0-9_.-]*android[A-Za-z0-9_.-]*$abiToken\.whl)""")
        val nativeWheel = nativeRegex.findAll(html).lastOrNull()?.groupValues?.getOrNull(1)
        pureFullUrl to nativeWheel
      }
    }.getOrDefault(null to null)
  }

  fun searchGitHubPythonPackage(pkgName: String): PackageCompatibilityReport? {
    val query = URLEncoder.encode("$pkgName in:name language:python", "UTF-8")
    return runCatching {
      val req = Request.Builder()
        .url("https://api.github.com/search/repositories?q=$query&sort=stars&order=desc&per_page=8")
        .header("User-Agent", "BotFactory-Android/2.0")
        .header("Accept", "application/vnd.github+json")
        .build()
      val items = httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val json = JSONObject(resp.body?.string() ?: return@use null)
        json.optJSONArray("items")
      } ?: return@runCatching null

      val targetNorm = normalizeSlug(pkgName)
      val candidates = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
      // Prefer exact name match, python-<pkg>, or <pkg>-python
      val prioritized = candidates.sortedByDescending { item ->
        val nameNorm = normalizeSlug(item.optString("name"))
        val stars = item.optInt("stargazers_count", 0).coerceAtMost(50000)
        val nameScore = when (nameNorm) {
          targetNorm -> 1_000_000
          "python-$targetNorm", "${targetNorm}-python", "${targetNorm}-py", "py-$targetNorm" -> 500_000
          else -> if (nameNorm.contains(targetNorm)) 10_000 else 0
        }
        nameScore + stars
      }

      for (item in prioritized.take(3)) {
        val fullName = item.optString("full_name")
        val nameNorm = normalizeSlug(item.optString("name"))
        // Only auto-accept close name matches when searching by bare package name
        val closeEnough = nameNorm == targetNorm ||
          nameNorm == "python-$targetNorm" ||
          nameNorm == "${targetNorm}-python" ||
          nameNorm == "${targetNorm}-py" ||
          nameNorm == "py-$targetNorm"
        if (!closeEnough) continue

        val owner = fullName.substringBefore('/')
        val repo = fullName.substringAfter('/')
        val defaultBranch = item.optString("default_branch", "main").ifBlank { "main" }
        val desc = item.optString("description", "")
        if (verifyGitHubRepoHasPythonFiles(owner, repo)) {
          val resolved = resolveGitHubRepo(owner, repo, defaultBranch, fallbackDescription = desc)
          if (resolved.status == CompatibilityStatus.PURE_PYTHON_COMPATIBLE) {
            return@runCatching resolved.copy(packageName = pkgName)
          }
        }
      }
      null
    }.getOrNull()
  }

  private fun verifyGitHubRepoHasPythonFiles(owner: String, repo: String): Boolean {
    return runCatching {
      val req = Request.Builder()
        .url("https://api.github.com/repos/$owner/$repo/contents")
        .header("User-Agent", "BotFactory-Android/2.0")
        .header("Accept", "application/vnd.github+json")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use false
        val arr = JSONArray(resp.body?.string() ?: return@use false)
        (0 until arr.length()).any { idx ->
          val name = arr.optJSONObject(idx)?.optString("name")?.lowercase().orEmpty()
          name == "pyproject.toml" || name == "setup.py" || name == "setup.cfg" ||
            name == "src" || name.endsWith(".py")
        }
      }
    }.getOrDefault(false)
  }

  private fun resolveGitHubRepo(
    owner: String,
    repo: String,
    branchHint: String?,
    fallbackDescription: String = ""
  ): PackageCompatibilityReport {
    val fullName = "$owner/$repo"
    // 1. Check latest GitHub release for a prebuilt Pure-Python .whl
    val releaseWheel = runCatching {
      val req = Request.Builder()
        .url("https://api.github.com/repos/$owner/$repo/releases/latest")
        .header("User-Agent", "BotFactory-Android/2.0")
        .header("Accept", "application/vnd.github+json")
        .build()
      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val json = JSONObject(resp.body?.string() ?: return@use null)
        val tag = json.optString("tag_name", "release").removePrefix("v")
        val assets = json.optJSONArray("assets") ?: return@use null
        for (i in 0 until assets.length()) {
          val asset = assets.optJSONObject(i) ?: continue
          val name = asset.optString("name")
          if (name.endsWith("-py3-none-any.whl", true) || name.endsWith("-py2.py3-none-any.whl", true)) {
            val dl = asset.optString("browser_download_url")
            if (dl.isNotBlank()) return@use Triple(name, dl, tag)
          }
        }
        null
      }
    }.getOrNull()

    if (releaseWheel != null) {
      return PackageCompatibilityReport(
        packageName = repo,
        requestedVersion = null,
        latestVersion = releaseWheel.third,
        summary = fallbackDescription.ifBlank { "إصدار GitHub الرسمي لـ $fullName" },
        status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
        pureWheelUrl = releaseWheel.second,
        pureWheelFilename = releaseWheel.first,
        sourceRepo = "GitHub ($fullName)",
        isSourceArchive = false
      )
    }

    // 2. Fall back to source archive zipball
    var branch = branchHint
    var summary = fallbackDescription
    if (branch == null) {
      runCatching {
        val req = Request.Builder()
          .url("https://api.github.com/repos/$owner/$repo")
          .header("User-Agent", "BotFactory-Android/2.0")
          .header("Accept", "application/vnd.github+json")
          .build()
        httpClient.newCall(req).execute().use { resp ->
          if (resp.isSuccessful) {
            val json = JSONObject(resp.body?.string() ?: "{}")
            branch = json.optString("default_branch", "main").ifBlank { "main" }
            if (summary.isBlank()) summary = json.optString("description", "")
          }
        }
      }
    }
    val ref = branch ?: "main"
    val zipUrl = "https://codeload.github.com/$owner/$repo/zip/refs/heads/$ref"
    return PackageCompatibilityReport(
      packageName = repo,
      requestedVersion = null,
      latestVersion = ref,
      summary = summary.ifBlank { "مستودع GitHub ($fullName)" },
      status = CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
      pureWheelUrl = zipUrl,
      pureWheelFilename = "$repo-$ref.zip",
      sourceRepo = "GitHub ($fullName)",
      isSourceArchive = true
    )
  }

  private fun matchesVersionInFilename(filename: String, requestedVersion: String): Boolean {
    val cleanVer = Regex.escape(requestedVersion.trim())
    return Regex("""[-_]$cleanVer(?:[-.]|\.tar\.gz|\.tgz|\.zip|\.whl)""", RegexOption.IGNORE_CASE).containsMatchIn(filename)
  }

  private fun extractVersionFromArtifactName(filename: String, pkgName: String): String? {
    val stem = filename.substringBeforeLast(".tar.gz").substringBeforeLast(".tgz")
      .substringBeforeLast(".zip").substringBeforeLast(".whl")
    val m = Regex("""-(\d+(?:\.\d+)+(?:[A-Za-z0-9._+]*)?)(?:-|$)""").find(stem)
    return m?.groupValues?.getOrNull(1)
  }

  private fun normalizeSlug(name: String): String =
    name.trim().lowercase().replace(Regex("[-_.]+"), "-")
}
