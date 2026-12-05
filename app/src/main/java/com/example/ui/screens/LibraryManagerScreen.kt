package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CompatibilityStatus
import com.example.data.model.CustomPackageRepository
import com.example.data.model.NativeRepoCatalogItem
import com.example.data.model.PackageAuditEntry
import com.example.data.model.PackageCompatibilityReport
import com.example.data.model.PackageInstallResult
import com.example.data.model.PipTerminalLine
import com.example.data.model.PythonEnvironmentInfo
import com.example.data.model.PythonPackageInfo
import com.example.data.model.TerminalLineKind
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TerminalBg
import com.example.ui.theme.TerminalBorder
import com.example.ui.theme.TerminalCommand
import com.example.ui.theme.TerminalStderr
import com.example.ui.theme.TerminalStdout
import com.example.ui.theme.TerminalSuccess
import com.example.ui.theme.TerminalWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryManagerScreen(
  pythonVersion: String,
  envInfo: PythonEnvironmentInfo,
  packages: List<PythonPackageInfo>,
  nativeCatalog: List<NativeRepoCatalogItem> = emptyList(),
  repositories: List<CustomPackageRepository> = emptyList(),
  isLoading: Boolean,
  installProgress: Pair<String, Float>?,
  searchResult: PackageCompatibilityReport?,
  installLogs: List<PackageInstallResult>,
  auditLogs: List<PackageAuditEntry>,
  blockedAttempts: List<Pair<String, String>>,
  terminalLines: List<PipTerminalLine>,
  isTerminalRunning: Boolean,
  onRefresh: () -> Unit,
  onSearchPyPi: (String) -> Unit,
  onClearSearchResult: () -> Unit,
  onInstallPackage: (String) -> Unit,
  onInstallLocalArchive: (android.net.Uri) -> Unit = {},
  onUpdatePackage: (String) -> Unit,
  onCheckUpdates: () -> Unit,
  onRepairPackage: (String) -> Unit,
  onInstallRequirements: (String) -> Unit,
  onUninstallPackage: (String) -> Unit,
  onResetEnvironment: () -> Unit,
  onClearWheelCache: () -> Unit,
  onRunTerminalCommand: (String) -> Unit,
  onClearTerminal: () -> Unit,
  onClearLogs: () -> Unit,
  onAddRepository: (String, String) -> Unit = { _, _ -> },
  onToggleRepository: (String, Boolean) -> Unit = { _, _ -> },
  onRemoveRepository: (String) -> Unit = {},
  modifier: Modifier = Modifier
) {
  val context = LocalContext.current
  var selectedTab by remember { mutableIntStateOf(0) }
  var packageInput by remember { mutableStateOf("") }
  var installedFilter by remember { mutableStateOf("") }
  var showRequirementsDialog by remember { mutableStateOf(false) }
  var showReposDialog by remember { mutableStateOf(false) }
  var requirementsText by remember { mutableStateOf("requests\nbeautifulsoup4\ntabulate\n") }
  var showResetConfirm by remember { mutableStateOf(false) }
  var detailPkg by remember { mutableStateOf<PythonPackageInfo?>(null) }

  val reqFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      val content = runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
      }.getOrNull()
      if (!content.isNullOrBlank()) {
        onInstallRequirements(content)
      }
    }
  }

  val localArchiveLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      onInstallLocalArchive(uri)
    }
  }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 900.dp)
    ) {
      // Header
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Package Manager", style = MaterialTheme.typography.headlineMedium)
          Text(
            text = "بيئة Python $pythonVersion المركزية • ${envInfo.primaryAbi} • ${repositories.count { it.enabled }} مستودعات نشطة",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        OutlinedButton(
          onClick = { showReposDialog = true },
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          modifier = Modifier.testTag("manage_repositories_button")
        ) {
          Icon(Icons.Rounded.Public, null, modifier = Modifier.size(17.dp))
          Spacer(Modifier.width(4.dp))
          Text("المستودعات", style = MaterialTheme.typography.labelMedium)
        }
        IconButton(onClick = onRefresh) {
          Icon(Icons.Rounded.Refresh, contentDescription = "تحديث البيئة")
        }
      }

      val tabs = listOf("التثبيت والبحث", "المكتبات", "Terminal", "البيئة والسجل")
      PrimaryTabRow(selectedTabIndex = selectedTab) {
        tabs.forEachIndexed { idx, title ->
          Tab(
            selected = selectedTab == idx,
            onClick = { selectedTab = idx },
            text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
          )
        }
      }

      when (selectedTab) {
        0 -> InstallAndSearchTab(
          packageInput = packageInput,
          onPackageInputChange = { packageInput = it },
          isLoading = isLoading,
          installProgress = installProgress,
          searchResult = searchResult,
          nativeCatalog = nativeCatalog,
          installedPackages = packages,
          installLogs = installLogs,
          activeRepoCount = repositories.count { it.enabled },
          onSearchPyPi = onSearchPyPi,
          onClearSearchResult = onClearSearchResult,
          onInstallPackage = onInstallPackage,
          onOpenRequirementsDialog = { showRequirementsDialog = true },
          onPickRequirementsFile = { reqFileLauncher.launch(arrayOf("text/*", "*/*")) },
          onPickLocalArchive = { localArchiveLauncher.launch(arrayOf("*/*")) },
          onOpenRepositoriesDialog = { showReposDialog = true },
          onClearLogs = onClearLogs
        )

        1 -> InstalledPackagesTab(
          envInfo = envInfo,
          packages = packages,
          filterQuery = installedFilter,
          onFilterChange = { installedFilter = it },
          isLoading = isLoading,
          onCheckUpdates = onCheckUpdates,
          onUpdatePackage = onUpdatePackage,
          onRepairPackage = onRepairPackage,
          onUninstallPackage = onUninstallPackage,
          onShowDetails = { detailPkg = it }
        )

        2 -> PipTerminalTab(
          lines = terminalLines,
          isRunning = isTerminalRunning,
          onRunCommand = onRunTerminalCommand,
          onClear = onClearTerminal
        )

        3 -> EnvironmentAndAuditTab(
          envInfo = envInfo,
          auditLogs = auditLogs,
          blockedAttempts = blockedAttempts,
          onRunCheck = onRefresh,
          onClearWheelCache = onClearWheelCache,
          onResetEnvironmentClick = { showResetConfirm = true }
        )
      }
    }
  }

  if (showRequirementsDialog) {
    AlertDialog(
      onDismissRequest = { showRequirementsDialog = false },
      title = { Text("تثبيت من requirements.txt أو كود Python") },
      text = {
        OutlinedTextField(
          value = requirementsText,
          onValueChange = { requirementsText = it },
          label = { Text("الصق أسماء المكتبات أو كود import وسيتم استخراجها تلقائياً") },
          minLines = 5,
          maxLines = 10,
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(onClick = {
          showRequirementsDialog = false
          onInstallRequirements(requirementsText)
        }) { Text("تثبيت الكل") }
      },
      dismissButton = {
        TextButton(onClick = { showRequirementsDialog = false }) { Text("إلغاء") }
      }
    )
  }

  if (showResetConfirm) {
    AlertDialog(
      onDismissRequest = { showResetConfirm = false },
      title = { Text("إعادة تهيئة البيئة المركزية؟") },
      text = {
        Text("سيتم حذف جميع المكتبات المثبتة داخل المجلد المركزي وإعادة ضبط البيئة. يمكنك إعادة تثبيتها لاحقاً في أي وقت.")
      },
      confirmButton = {
        Button(
          onClick = {
            showResetConfirm = false
            onResetEnvironment()
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) { Text("إعادة تهيئة") }
      },
      dismissButton = {
        TextButton(onClick = { showResetConfirm = false }) { Text("إلغاء") }
      }
    )
  }

  if (showReposDialog) {
    RepositoriesManagerDialog(
      repositories = repositories,
      onAddRepository = onAddRepository,
      onToggleRepository = onToggleRepository,
      onRemoveRepository = onRemoveRepository,
      onDismiss = { showReposDialog = false }
    )
  }

  detailPkg?.let { pkg ->
    AlertDialog(
      onDismissRequest = { detailPkg = null },
      title = { Text(pkg.name, fontFamily = JetBrainsMonoFontFamily) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("الإصدار المثبت: ${pkg.version}")
          if (!pkg.sourceRepo.isNullOrBlank()) Text("المستودع: ${pkg.sourceRepo}")
          if (pkg.latestVersion != null) Text("أحدث إصدار متاح: ${pkg.latestVersion}")
          Text("النطاق: ${if (pkg.isUserInstalled) "مكتبة مركزية مشتركة" else "نواة Chaquopy المدمجة"}")
          if (pkg.isNative && pkg.targetAbi != null) {
            Text("النوع: Android Native ABI (${pkg.targetAbi})")
          }
          if (!pkg.sha256.isNullOrBlank()) {
            Text(
              "SHA-256: ${pkg.sha256.take(24)}...",
              fontFamily = JetBrainsMonoFontFamily,
              style = MaterialTheme.typography.labelSmall
            )
          }
          if (pkg.sizeBytes > 0) Text("الحجم: ${formatBytes(pkg.sizeBytes)}")
          if (!pkg.wheelFilename.isNullOrBlank()) {
            Text("Wheel: ${pkg.wheelFilename}", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall)
          }
          if (pkg.summary.isNotBlank()) Text("الوصف: ${pkg.summary}")
          Text(
            "التبعيات: ${pkg.dependencies.joinToString(", ").ifBlank { "لا توجد تبعيات إضافية" }}",
            style = MaterialTheme.typography.bodySmall
          )
        }
      },
      confirmButton = {
        TextButton(onClick = { detailPkg = null }) { Text("إغلاق") }
      }
    )
  }
}

@Composable
private fun RepositoriesManagerDialog(
  repositories: List<CustomPackageRepository>,
  onAddRepository: (String, String) -> Unit,
  onToggleRepository: (String, Boolean) -> Unit,
  onRemoveRepository: (String) -> Unit,
  onDismiss: () -> Unit
) {
  var repoName by remember { mutableStateOf("") }
  var repoUrl by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("إدارة مستودعات المكتبات (${repositories.size})") },
    text = {
      LazyColumn(
        modifier = Modifier
          .fillMaxWidth()
          .height(380.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        item {
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Text("إضافة مستودع مخصص جديد (PEP 503 / PyPI Mirror):", style = MaterialTheme.typography.labelLarge)
              OutlinedTextField(
                value = repoName,
                onValueChange = { repoName = it },
                label = { Text("اسم المستودع (اختياري)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
              )
              OutlinedTextField(
                value = repoUrl,
                onValueChange = { repoUrl = it },
                label = { Text("رابط المستودع (https://.../simple)") },
                singleLine = true,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("custom_repo_url_input")
              )
              Button(
                onClick = {
                  if (repoUrl.isNotBlank()) {
                    onAddRepository(repoName, repoUrl)
                    repoName = ""
                    repoUrl = ""
                  }
                },
                enabled = repoUrl.isNotBlank(),
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("add_custom_repo_button")
              ) {
                Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("إضافة المستودع")
              }
            }
          }
        }

        items(repositories, key = { it.id }) { repo ->
          Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(repo.name, style = MaterialTheme.typography.titleSmall)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Text(
                    repo.url,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                }
                Text(
                  repo.type.arabicLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary
                )
              }
              if (!repo.isBuiltIn) {
                IconButton(onClick = { onRemoveRepository(repo.id) }) {
                  Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المستودع", tint = MaterialTheme.colorScheme.error)
                }
              }
              Switch(
                checked = repo.enabled,
                onCheckedChange = { onToggleRepository(repo.id, it) }
              )
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("تم") }
    }
  )
}

@Composable
private fun InstallAndSearchTab(
  packageInput: String,
  onPackageInputChange: (String) -> Unit,
  isLoading: Boolean,
  installProgress: Pair<String, Float>?,
  searchResult: PackageCompatibilityReport?,
  nativeCatalog: List<NativeRepoCatalogItem>,
  installedPackages: List<PythonPackageInfo>,
  installLogs: List<PackageInstallResult>,
  activeRepoCount: Int,
  onSearchPyPi: (String) -> Unit,
  onClearSearchResult: () -> Unit,
  onInstallPackage: (String) -> Unit,
  onOpenRequirementsDialog: () -> Unit,
  onPickRequirementsFile: () -> Unit,
  onPickLocalArchive: () -> Unit,
  onOpenRepositoriesDialog: () -> Unit,
  onClearLogs: () -> Unit
) {
  val quickExamples = listOf(
    "numpy", "pillow", "pandas", "matplotlib", "lxml", "requests", "beautifulsoup4", "flask", "tabulate", "pyTelegramBotAPI", "arabic-reshaper"
  )

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          OutlinedTextField(
            value = packageInput,
            onValueChange = onPackageInputChange,
            label = { Text("اسم المكتبة أو رابط المستودع / GitHub / .whl") },
            supportingText = {
              Text(
                "يدعم البحث التلقائي في $activeRepoCount مستودعات + رابط GitHub + git+https + ملف .whl/.tar.gz/.zip مباشرة",
                style = MaterialTheme.typography.labelSmall
              )
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("package_install_input")
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Button(
              onClick = {
                if (packageInput.isNotBlank()) {
                  onInstallPackage(packageInput)
                }
              },
              enabled = !isLoading && packageInput.isNotBlank(),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .weight(1f)
                .height(46.dp)
                .testTag("package_install_button")
            ) {
              if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              } else {
                Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
              }
              Spacer(Modifier.width(6.dp))
              Text("Install")
            }
            OutlinedButton(
              onClick = {
                if (packageInput.isNotBlank()) onSearchPyPi(packageInput)
              },
              enabled = !isLoading && packageInput.isNotBlank(),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .height(46.dp)
                .testTag("package_search_button")
            ) {
              Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("فحص وبحث")
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            OutlinedButton(
              onClick = onOpenRequirementsDialog,
              enabled = !isLoading,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f)
            ) {
              Text("لصق requirements.txt", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
              onClick = onPickRequirementsFile,
              enabled = !isLoading,
              shape = RoundedCornerShape(12.dp)
            ) {
              Icon(Icons.Rounded.FileUpload, null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("استيراد .txt / .py")
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              onClick = onPickLocalArchive,
              enabled = !isLoading,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("تثبيت .whl / .zip / .tar.gz محلي", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
              onClick = onOpenRepositoriesDialog,
              enabled = !isLoading,
              shape = RoundedCornerShape(12.dp)
            ) {
              Icon(Icons.Rounded.Public, null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("إضافة مستودع")
            }
          }

          if (installProgress != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(installProgress.first, style = MaterialTheme.typography.labelSmall)
              LinearProgressIndicator(
                progress = { installProgress.second },
                modifier = Modifier.fillMaxWidth()
              )
            }
          }
        }
      }
    }

    // Quick Chips
    item {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("اختبار سريع للمكتبات الشائعة:", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(quickExamples) { pkg ->
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              modifier = Modifier.clickable {
                onPackageInputChange(pkg)
                onSearchPyPi(pkg)
              }
            ) {
              Text(
                text = pkg,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
              )
            }
          }
        }
      }
    }

    // PyPI Search / Compatibility Preview Card
    if (searchResult != null) {
      item {
        CompatibilityReportCard(
          report = searchResult,
          isLoading = isLoading,
          onInstall = { onInstallPackage(searchResult.packageName) },
          onDismiss = onClearSearchResult
        )
      }
    }

    // Android Native Package Repository Catalog
    if (nativeCatalog.isNotEmpty()) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            "مستودع أندرويد الأصلي (Native ABI · Python 3.11)",
            style = MaterialTheme.typography.titleMedium
          )
          Text(
            "مكتبات C/C++/Fortran المجهزة والموثقة ببصمة SHA-256 و ELF ABI للتثبيت المركزي الفوري",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
      items(nativeCatalog, key = { "native_${it.name}" }) { item ->
        val isInstalled = installedPackages.any { it.name.equals(item.name, ignoreCase = true) }
        NativeRepoItemCard(
          item = item,
          isInstalled = isInstalled,
          isLoading = isLoading,
          onInstall = { onInstallPackage(item.name) }
        )
      }
    }

    // Operation Results
    if (installLogs.isNotEmpty()) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text("نتائج التثبيت والتحقق", style = MaterialTheme.typography.titleMedium)
          TextButton(onClick = onClearLogs) { Text("مسح") }
        }
      }
      items(installLogs) { res ->
        when (res) {
          is PackageInstallResult.Success -> ResultBannerCard(
            icon = Icons.Rounded.CheckCircle,
            tint = MaterialTheme.colorScheme.secondary,
            title = "${res.packageName} (${res.version})",
            body = res.details
          )
          is PackageInstallResult.AndroidLimitation -> ResultBannerCard(
            icon = Icons.Rounded.WarningAmber,
            tint = MaterialTheme.colorScheme.tertiary,
            title = "${res.packageName} — غير متوافق مع التثبيت المباشر",
            body = "السبب: ${res.reason}\nالحل المقترح: ${res.alternative}"
          )
          is PackageInstallResult.Failure -> ResultBannerCard(
            icon = Icons.Rounded.ErrorOutline,
            tint = MaterialTheme.colorScheme.error,
            title = "فشل تثبيت ${res.packageName}",
            body = res.error
          )
        }
      }
    }
  }
}

@Composable
private fun CompatibilityReportCard(
  report: PackageCompatibilityReport,
  isLoading: Boolean,
  onInstall: () -> Unit,
  onDismiss: () -> Unit
) {
  val badgeColor = when (report.status) {
    CompatibilityStatus.PURE_PYTHON_COMPATIBLE,
    CompatibilityStatus.ANDROID_NATIVE_REPO,
    CompatibilityStatus.ALREADY_INSTALLED -> MaterialTheme.colorScheme.secondary
    CompatibilityStatus.BUILD_REQUIRED_NDK,
    CompatibilityStatus.CHAQUOPY_BUILD_TIME_NATIVE -> MaterialTheme.colorScheme.tertiary
    else -> MaterialTheme.colorScheme.error
  }

  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.2.dp, badgeColor.copy(alpha = 0.5f))
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(report.packageName, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleMedium)
          report.latestVersion?.let {
            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
              Text(it, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
          }
        }
        Surface(shape = RoundedCornerShape(8.dp), color = badgeColor.copy(alpha = 0.16f)) {
          Text(
            text = report.status.arabicBadge,
            style = MaterialTheme.typography.labelSmall,
            color = badgeColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
          )
        }
      }

      if (report.summary.isNotBlank()) {
        Text(report.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Text(
        "المصدر: ${report.sourceRepo}" + if (report.isSourceArchive) " (أرشيف مصدر Pure-Python)" else "",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary
      )
      if (!report.expectedAbi.isNullOrBlank()) {
        Text(
          "المعمارية المستهدفة: ${report.expectedAbi} • الحد الأدنى API ${report.minApiLevel}",
          fontFamily = JetBrainsMonoFontFamily,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.secondary
        )
      }
      if (report.dependencies.isNotEmpty()) {
        Text(
          "التبعيات: ${report.dependencies.joinToString(", ")}",
          fontFamily = JetBrainsMonoFontFamily,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
      if (report.reason.isNotBlank()) {
        Text(report.reason, style = MaterialTheme.typography.bodySmall, color = badgeColor)
      }
      if (report.alternative.isNotBlank()) {
        Text("الحل البديل: ${report.alternative}", style = MaterialTheme.typography.bodySmall)
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (report.status == CompatibilityStatus.PURE_PYTHON_COMPATIBLE ||
          report.status == CompatibilityStatus.ANDROID_NATIVE_REPO
        ) {
          Button(
            onClick = onInstall,
            enabled = !isLoading,
            modifier = Modifier.weight(1f)
          ) {
            Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("تثبيت في البيئة المركزية")
          }
        }
        TextButton(onClick = onDismiss) { Text("إخفاء") }
      }
    }
  }
}

@Composable
private fun NativeRepoItemCard(
  item: NativeRepoCatalogItem,
  isInstalled: Boolean,
  isLoading: Boolean,
  onInstall: () -> Unit
) {
  val statusColor = when {
    item.requiresNdkBuild -> MaterialTheme.colorScheme.tertiary
    item.isAvailableForDevice -> MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.error
  }
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f))
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(item.name, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleSmall)
          Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Text(
              item.version,
              fontFamily = JetBrainsMonoFontFamily,
              style = MaterialTheme.typography.labelSmall,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
          }
          if (item.sizeBytes > 0) {
            Text(
              formatBytes(item.sizeBytes),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
        if (item.isAvailableForDevice && !item.requiresNdkBuild) {
          Button(
            onClick = onInstall,
            enabled = !isLoading && !isInstalled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.testTag("native_install_${item.name.lowercase()}")
          ) {
            Text(if (isInstalled) "مثبتة" else "تثبيت", style = MaterialTheme.typography.labelMedium)
          }
        } else {
          Surface(shape = RoundedCornerShape(8.dp), color = statusColor.copy(alpha = 0.14f)) {
            Text(
              text = if (item.requiresNdkBuild) "يتطلب NDK cp311" else "ABI غير متوافق",
              style = MaterialTheme.typography.labelSmall,
              color = statusColor,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
          }
        }
      }
      if (item.summary.isNotBlank()) {
        Text(item.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (item.supportedAbis.isNotEmpty()) {
        Text(
          "ABI: ${item.supportedAbis.joinToString(", ")} • API ${item.minApiLevel}+",
          fontFamily = JetBrainsMonoFontFamily,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary
        )
      }
      if (item.reason.isNotBlank()) {
        Text(item.reason, style = MaterialTheme.typography.labelSmall, color = statusColor)
      }
      if (item.alternative.isNotBlank()) {
        Text("الحل: ${item.alternative}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}

@Composable
private fun InstalledPackagesTab(
  envInfo: PythonEnvironmentInfo,
  packages: List<PythonPackageInfo>,
  filterQuery: String,
  onFilterChange: (String) -> Unit,
  isLoading: Boolean,
  onCheckUpdates: () -> Unit,
  onUpdatePackage: (String) -> Unit,
  onRepairPackage: (String) -> Unit,
  onUninstallPackage: (String) -> Unit,
  onShowDetails: (PythonPackageInfo) -> Unit
) {
  val filtered = remember(packages, filterQuery) {
    if (filterQuery.isBlank()) packages
    else packages.filter { it.name.contains(filterQuery.trim(), ignoreCase = true) }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    // Summary Dashboard Grid
    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          MiniMetricCard("إجمالي المكتبات", envInfo.totalPackagesCount.toString(), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
          MiniMetricCard("حجم البيئة", formatBytes(envInfo.totalSizeBytes), MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
          MiniMetricCard("تحتاج تحديثاً", envInfo.updatesAvailableCount.toString(), MaterialTheme.colorScheme.tertiary, Modifier.weight(1f))
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          MiniMetricCard("Python", envInfo.pythonVersion, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
          MiniMetricCard(
            "حالة البيئة",
            if (envInfo.isHealthy) "سليمة" else "تعارض (${envInfo.conflicts.size})",
            if (envInfo.isHealthy) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
            Modifier.weight(1f)
          )
          MiniMetricCard("غير متوافقة", envInfo.incompatibleCount.toString(), MaterialTheme.colorScheme.error, Modifier.weight(1f))
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        OutlinedTextField(
          value = filterQuery,
          onValueChange = onFilterChange,
          placeholder = { Text("تصفية المكتبات المثبتة...") },
          leadingIcon = { Icon(Icons.Rounded.Search, null) },
          singleLine = true,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f)
        )
        OutlinedButton(
          onClick = onCheckUpdates,
          enabled = !isLoading,
          modifier = Modifier.height(52.dp)
        ) {
          Icon(Icons.Rounded.SystemUpdateAlt, null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text("التحديثات")
        }
      }
    }

    items(filtered, key = { "${it.name}_${it.isUserInstalled}" }) { pkg ->
      Card(
        modifier = Modifier
          .fillMaxWidth()
          .clickable { onShowDetails(pkg) },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
          1.dp,
          if (pkg.isCorrupted) MaterialTheme.colorScheme.error
          else if (pkg.hasUpdate) MaterialTheme.colorScheme.tertiary
          else MaterialTheme.colorScheme.outlineVariant
        )
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(pkg.name, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleSmall)
              Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Text(
                  pkg.version,
                  fontFamily = JetBrainsMonoFontFamily,
                  style = MaterialTheme.typography.labelSmall,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
              }
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (pkg.isUserInstalled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
              ) {
                Text(
                  text = if (pkg.isNative && pkg.targetAbi != null) "Native · ${pkg.targetAbi}"
                  else if (pkg.isUserInstalled) "مركزية" else "مدمجة",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (pkg.isUserInstalled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
              }
              if (pkg.hasUpdate && pkg.latestVersion != null) {
                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)) {
                  Text(
                    "تحديث ${pkg.latestVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                  )
                }
              }
              if (!pkg.sourceRepo.isNullOrBlank()) {
                Surface(
                  shape = RoundedCornerShape(6.dp),
                  color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                  Text(
                    pkg.sourceRepo,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                  )
                }
              }
            }
            if (pkg.summary.isNotBlank()) {
              Text(
                pkg.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          if (pkg.isUserInstalled) {
            if (pkg.hasUpdate) {
              IconButton(onClick = { onUpdatePackage(pkg.name) }) {
                Icon(Icons.Rounded.SystemUpdateAlt, contentDescription = "تحديث", tint = MaterialTheme.colorScheme.tertiary)
              }
            }
            IconButton(onClick = { onRepairPackage(pkg.name) }) {
              Icon(Icons.Rounded.Build, contentDescription = "إصلاح", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { onUninstallPackage(pkg.name) }) {
              Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = MaterialTheme.colorScheme.error)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PipTerminalTab(
  lines: List<PipTerminalLine>,
  isRunning: Boolean,
  onRunCommand: (String) -> Unit,
  onClear: () -> Unit
) {
  var commandInput by remember { mutableStateOf("") }
  val listState = rememberLazyListState()

  LaunchedEffect(lines.size) {
    if (lines.isNotEmpty()) {
      listState.animateScrollToItem(lines.lastIndex)
    }
  }

  val presetCommands = listOf(
    "pip list",
    "pip freeze",
    "pip install requests",
    "pip install matplotlib",
    "pip show requests",
    "pip check",
    "python --version",
    "python -c \"import sys; print(sys.version)\"",
    "which python",
    "env"
  )

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(16.dp)
      .imePadding(),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.primary)
        Text("طرفية Python و pip المركزية", style = MaterialTheme.typography.titleSmall)
      }
      IconButton(onClick = onClear) {
        Icon(Icons.Rounded.ClearAll, contentDescription = "مسح الطرفية")
      }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(presetCommands) { cmd ->
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.clickable { commandInput = cmd }
          ) {
            Text(
              text = cmd,
              fontFamily = JetBrainsMonoFontFamily,
              style = MaterialTheme.typography.labelSmall,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
          }
        }
      }

      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .clip(RoundedCornerShape(16.dp))
          .background(TerminalBg)
          .border(1.dp, TerminalBorder, RoundedCornerShape(16.dp))
          .padding(12.dp)
          .testTag("pip_terminal_output")
      ) {
        LazyColumn(
          state = listState,
          verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          items(lines) { line ->
            val color = when (line.kind) {
              TerminalLineKind.COMMAND -> TerminalCommand
              TerminalLineKind.STDOUT -> TerminalStdout
              TerminalLineKind.SUCCESS -> TerminalSuccess
              TerminalLineKind.WARNING -> TerminalWarning
              TerminalLineKind.ERROR -> TerminalStderr
            }
            Text(
              text = line.text,
              fontFamily = JetBrainsMonoFontFamily,
              fontSize = 12.sp,
              lineHeight = 18.sp,
              color = color
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        OutlinedTextField(
          value = commandInput,
          onValueChange = { commandInput = it },
          placeholder = { Text("pip install requests", fontFamily = JetBrainsMonoFontFamily) },
          singleLine = true,
          textStyle = androidx.compose.ui.text.TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .weight(1f)
            .testTag("pip_terminal_input")
        )
        Button(
          onClick = {
            if (commandInput.isNotBlank() && !isRunning) {
              onRunCommand(commandInput)
              commandInput = ""
            }
          },
          enabled = !isRunning && commandInput.isNotBlank(),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .height(52.dp)
            .testTag("pip_terminal_run_button")
        ) {
          if (isRunning) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "تنفيذ الأمر")
          }
        }
      }
    }
  }
}

@Composable
private fun EnvironmentAndAuditTab(
  envInfo: PythonEnvironmentInfo,
  auditLogs: List<PackageAuditEntry>,
  blockedAttempts: List<Pair<String, String>>,
  onRunCheck: () -> Unit,
  onClearWheelCache: () -> Unit,
  onResetEnvironmentClick: () -> Unit
) {
  val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
            Text("تشخيص بيئة Python المشتركة", style = MaterialTheme.typography.titleMedium)
          }
          EnvDetailLine("Python Version", envInfo.pythonVersion)
          EnvDetailLine("Android API / ABI", "API ${envInfo.androidApiLevel} • ${envInfo.supportedAbis.joinToString(", ")}")
          EnvDetailLine("site-packages", envInfo.sitePackagesPath)
          EnvDetailLine("Wheel Cache", "${envInfo.wheelCachePath} (${formatBytes(envInfo.cacheSizeBytes)})")
          EnvDetailLine("PYTHONPATH", envInfo.pythonPath)

          if (envInfo.conflicts.isNotEmpty()) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.errorContainer
            ) {
              Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("تعارضات أو تبعيات مفقودة:", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                envInfo.conflicts.forEach {
                  Text("• $it", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall)
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(onClick = onRunCheck, modifier = Modifier.weight(1f)) {
              Text("فحص البيئة")
            }
            OutlinedButton(onClick = onClearWheelCache, modifier = Modifier.weight(1f)) {
              Text("مسح الكاش")
            }
          }
          OutlinedButton(
            onClick = onResetEnvironmentClick,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth()
          ) {
            Icon(Icons.Rounded.RestartAlt, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("إعادة تهيئة البيئة المركزية")
          }
        }
      }
    }

    if (blockedAttempts.isNotEmpty()) {
      item {
        Text("مكتبات غير متوافقة تم رصدها (${blockedAttempts.size})", style = MaterialTheme.typography.titleMedium)
      }
      items(blockedAttempts) { (name, reason) ->
        ResultBannerCard(
          icon = Icons.Rounded.WarningAmber,
          tint = MaterialTheme.colorScheme.tertiary,
          title = name,
          body = reason
        )
      }
    }

    item {
      Text("سجل عمليات المكتبات (${auditLogs.size})", style = MaterialTheme.typography.titleMedium)
    }

    if (auditLogs.isEmpty()) {
      item {
        Text("لا توجد عمليات مسجلة بعد.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else {
      items(auditLogs, key = { it.id }) { entry ->
        Card(
          shape = RoundedCornerShape(12.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = "${entry.action}: ${entry.packageName} (${entry.version})",
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.titleSmall,
                color = if (entry.success) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
              )
              Text(
                text = fmt.format(Date(entry.timestamp)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Text(entry.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }
  }
}

@Composable
private fun EnvDetailLine(label: String, value: String) {
  Column {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Text(
        value,
        fontFamily = JetBrainsMonoFontFamily,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}

@Composable
private fun MiniMetricCard(
  title: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier
) {
  Card(
    modifier = modifier,
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
      Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
      Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = accent, maxLines = 1)
    }
  }
}

@Composable
private fun ResultBannerCard(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  tint: Color,
  title: String,
  body: String
) {
  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = tint.copy(alpha = 0.1f)),
    border = BorderStroke(1.dp, tint.copy(alpha = 0.4f))
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.Top
    ) {
      Icon(icon, null, tint = tint)
      Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = tint)
        Text(body, style = MaterialTheme.typography.bodySmall)
      }
    }
  }
}

private fun formatBytes(bytes: Long): String {
  return when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
  }
}
