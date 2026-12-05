package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.BotEntity
import com.example.data.db.ExecutionLogEntity
import com.example.data.model.BotDependencyLogEntry
import com.example.data.model.BotDependencyReport
import com.example.data.model.BotDependencyStatus
import com.example.data.model.BotDetectedDependency
import com.example.data.model.BotIconKey
import com.example.data.model.BotStatus
import com.example.data.model.LiveExecutionState
import com.example.data.model.ProjectFileItem
import com.example.ui.components.BotIconBadge
import com.example.ui.components.StoragePermissionCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TerminalBg
import com.example.ui.theme.TerminalBorder
import com.example.ui.theme.TerminalStderr
import com.example.ui.theme.TerminalStdout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotControlScreen(
  bot: BotEntity,
  liveState: LiveExecutionState?,
  logs: List<ExecutionLogEntity>,
  dependencyReport: BotDependencyReport?,
  isDepsSyncing: Boolean,
  hasStoragePermission: Boolean,
  onRefreshStoragePermission: () -> Unit,
  onScanDependencies: (BotEntity) -> Unit,
  onAutoInstallDependencies: (BotEntity) -> Unit,
  onClearDependencyLogs: (BotEntity) -> Unit,
  onBack: () -> Unit,
  onRunBot: (BotEntity) -> Unit,
  onStopBot: (String) -> Unit,
  onRestartBot: (BotEntity) -> Unit,
  onClearConsole: (String) -> Unit,
  onTrustBot: (String) -> Unit,
  onOpenEditor: (String, String?) -> Unit,
  onUpdateSettings: (String, String, Int, String) -> Unit,
  onClearLogs: (String) -> Unit,
  onExportZip: (BotEntity) -> Unit,
  onDeleteBot: (BotEntity) -> Unit,
  onListFiles: suspend (BotEntity) -> List<ProjectFileItem>,
  onImportFile: suspend (BotEntity, Uri) -> String,
  onExportFile: suspend (BotEntity, String, Uri) -> Unit
) {
  BackHandler(onBack = onBack)

  val scope = rememberCoroutineScope()
  val clipboard = LocalClipboardManager.current
  var selectedTab by remember { mutableIntStateOf(0) }
  var projectFiles by remember { mutableStateOf<List<ProjectFileItem>>(emptyList()) }
  var showSecurityDialog by remember { mutableStateOf(false) }
  var showDeleteDialog by remember { mutableStateOf(false) }
  var fileToExport by remember { mutableStateOf<String?>(null) }

  val isRunning = liveState?.isRunning == true || bot.status == BotStatus.RUNNING.code
  val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

  LaunchedEffect(bot.id, selectedTab, isRunning) {
    projectFiles = onListFiles(bot)
    onScanDependencies(bot)
  }

  val importFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching { onImportFile(bot, uri) }
        projectFiles = onListFiles(bot)
      }
    }
  }

  val exportFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("text/plain")
  ) { uri ->
    val target = fileToExport
    if (uri != null && target != null) {
      scope.launch {
        runCatching { onExportFile(bot, target, uri) }
      }
    }
  }

  fun requestRun() {
    if (bot.isImported && !bot.isTrusted) {
      showSecurityDialog = true
    } else {
      onRunBot(bot)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotIconBadge(iconKey = BotIconKey.fromKey(bot.iconKey), accentIndex = bot.accentIndex, size = 34.dp)
            Column {
              Text(bot.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
              Text(
                text = if (isRunning) "يعمل الآن..." else BotStatus.fromCode(bot.status).arabicLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
          }
        },
        actions = {
          IconButton(
            onClick = { onOpenEditor(bot.id, bot.entryPoint) },
            modifier = Modifier.testTag("control_edit_code_button")
          ) {
            Icon(Icons.Rounded.Code, contentDescription = "تعديل الأكواد")
          }
          IconButton(onClick = { onExportZip(bot) }) {
            Icon(Icons.Rounded.FileDownload, contentDescription = "تصدير ZIP")
          }
        }
      )
    }
  ) { innerPadding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentAlignment = Alignment.TopCenter
    ) {
      Column(
        modifier = Modifier
          .fillMaxSize()
          .widthIn(max = 900.dp)
      ) {
        // Untrusted Security Warning Banner
        if (bot.isImported && !bot.isTrusted) {
          Surface(
            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(14.dp)
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
              Column(modifier = Modifier.weight(1f)) {
                Text("مشروع مستورد غير موثوق بعد", style = MaterialTheme.typography.titleSmall)
                Text(
                  "راجع ملفات الكود قبل التشغيل للتأكد من أمانها.",
                  style = MaterialTheme.typography.bodySmall
                )
              }
              TextButton(onClick = { onTrustBot(bot.id) }) {
                Text("اعتماد")
              }
            }
          }
        }

        // Action Toolbar (Run / Stop / Restart / Edit)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Button(
            onClick = { if (isRunning) onStopBot(bot.id) else requestRun() },
            colors = ButtonDefaults.buttonColors(
              containerColor = if (isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .weight(1f)
              .height(46.dp)
              .testTag("control_run_stop_button")
          ) {
            Icon(if (isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null)
            Spacer(Modifier.width(6.dp))
            Text(if (isRunning) "إيقاف" else "تشغيل")
          }
          OutlinedButton(
            onClick = {
              if (bot.isImported && !bot.isTrusted) showSecurityDialog = true
              else onRestartBot(bot)
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.height(46.dp)
          ) {
            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("إعادة")
          }
          OutlinedButton(
            onClick = { onOpenEditor(bot.id, bot.entryPoint) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.height(46.dp)
          ) {
            Icon(Icons.Rounded.Code, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("الأكواد")
          }
        }

        val missingCount = dependencyReport?.missingCount ?: 0
        val depsLabel = if (missingCount > 0) "المكتبات ($missingCount)" else "المكتبات"
        val tabs = listOf("الطرفية", depsLabel, "الملفات", "الإعدادات", "السجل")
        PrimaryScrollableTabRow(
          selectedTabIndex = selectedTab,
          edgePadding = 8.dp
        ) {
          tabs.forEachIndexed { idx, title ->
            Tab(
              selected = selectedTab == idx,
              onClick = { selectedTab = idx },
              text = { Text(title, maxLines = 1) }
            )
          }
        }

        when (selectedTab) {
          0 -> ConsoleTab(
            liveState = liveState,
            latestLog = logs.firstOrNull(),
            timeFormat = timeFormat,
            onCopyOutput = {
              val text = liveState?.consoleLines?.joinToString("\n") { it.text }
                ?: logs.firstOrNull()?.let { it.outputText + "\n" + it.errorText }.orEmpty()
              clipboard.setText(AnnotatedString(text))
            },
            onClearConsole = { onClearConsole(bot.id) }
          )

          1 -> BotDependenciesTab(
            report = dependencyReport,
            isSyncing = isDepsSyncing,
            timeFormat = timeFormat,
            onScan = { onScanDependencies(bot) },
            onAutoInstall = { onAutoInstallDependencies(bot) },
            onClearLogs = { onClearDependencyLogs(bot) }
          )

          2 -> FilesTab(
            bot = bot,
            files = projectFiles,
            hasStoragePermission = hasStoragePermission,
            onRefreshStoragePermission = onRefreshStoragePermission,
            onOpenFile = { rel -> onOpenEditor(bot.id, rel) },
            onImportFileClick = { importFileLauncher.launch(arrayOf("*/*")) },
            onExportFileClick = { rel ->
              fileToExport = rel
              exportFileLauncher.launch(rel.substringAfterLast('/'))
            }
          )

          3 -> SettingsTab(
            bot = bot,
            onSaveSettings = { entry, timeout, json ->
              onUpdateSettings(bot.id, entry, timeout, json)
            },
            onDeleteBotClick = { showDeleteDialog = true }
          )

          4 -> LogsTab(
            logs = logs,
            timeFormat = timeFormat,
            onClearLogs = { onClearLogs(bot.id) }
          )
        }
      }
    }
  }

  if (showSecurityDialog) {
    AlertDialog(
      onDismissRequest = { showSecurityDialog = false },
      icon = { Icon(Icons.Rounded.Shield, null, tint = MaterialTheme.colorScheme.tertiary) },
      title = { Text("تحذير أمان المشروع المستورد") },
      text = { Text("هذا المشروع مستورد من أرشيف خارجي ولم تتم مراجعته بعد. هل تريد اعتماده وتشغيله؟") },
      confirmButton = {
        Button(onClick = {
          onTrustBot(bot.id)
          onRunBot(bot.copy(isTrusted = true))
          showSecurityDialog = false
        }) { Text("تأكيد وتشغيل") }
      },
      dismissButton = {
        TextButton(onClick = {
          showSecurityDialog = false
          onOpenEditor(bot.id, bot.entryPoint)
        }) { Text("فتح الأكواد أولاً") }
      }
    )
  }

  if (showDeleteDialog) {
    AlertDialog(
      onDismissRequest = { showDeleteDialog = false },
      title = { Text("حذف الروبوت") },
      text = { Text("سيتم حذف \"${bot.name}\" وجميع ملفاته وسجلاته بشكل دائم.") },
      confirmButton = {
        Button(
          onClick = {
            showDeleteDialog = false
            onDeleteBot(bot)
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) { Text("حذف") }
      },
      dismissButton = {
        TextButton(onClick = { showDeleteDialog = false }) { Text("إلغاء") }
      }
    )
  }
}

@Composable
private fun ConsoleTab(
  liveState: LiveExecutionState?,
  latestLog: ExecutionLogEntity?,
  timeFormat: SimpleDateFormat,
  onCopyOutput: () -> Unit,
  onClearConsole: () -> Unit
) {
  val listState = rememberLazyListState()
  val lines = liveState?.consoleLines ?: emptyList()

  LaunchedEffect(lines.size) {
    if (lines.isNotEmpty()) {
      listState.animateScrollToItem(lines.lastIndex)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    // Timing & Process Metadata Bar
    val startText = liveState?.startedAt?.let { timeFormat.format(Date(it)) }
      ?: latestLog?.startedAt?.let { timeFormat.format(Date(it)) } ?: "—"
    val endText = liveState?.finishedAt?.let { timeFormat.format(Date(it)) }
      ?: latestLog?.finishedAt?.let { timeFormat.format(Date(it)) } ?: "—"
    val statusText = liveState?.statusLabel ?: when (latestLog?.status) {
      "SUCCESS" -> "مكتمل (0)"
      "ERROR" -> "خطأ (${latestLog.exitCode})"
      "STOPPED" -> "متوقف"
      "TIMEOUT" -> "انتهت المهلة"
      else -> "جاهز للتشغيل"
    }

    Card(
      shape = RoundedCornerShape(14.dp),
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column {
          Text("الحالة: $statusText", style = MaterialTheme.typography.titleSmall)
          Text(
            "البداية: $startText  •  النهاية: $endText",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Row {
          IconButton(onClick = onCopyOutput) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = "نسخ المخرجات")
          }
          IconButton(onClick = onClearConsole) {
            Icon(Icons.Rounded.ClearAll, contentDescription = "مسح الطرفية")
          }
        }
      }
    }

    // Terminal Box (LTR)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .clip(RoundedCornerShape(16.dp))
          .background(TerminalBg)
          .border(1.dp, TerminalBorder, RoundedCornerShape(16.dp))
          .padding(12.dp)
          .testTag("bot_terminal_output")
      ) {
        if (lines.isEmpty() && latestLog == null) {
          Text(
            text = "# Terminal ready. Tap (تشغيل) above to execute Python locally...",
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        } else if (lines.isEmpty() && latestLog != null) {
          LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (latestLog.outputText.isNotBlank()) {
              item {
                Text(
                  text = latestLog.outputText,
                  fontFamily = JetBrainsMonoFontFamily,
                  fontSize = 13.sp,
                  color = TerminalStdout
                )
              }
            }
            if (latestLog.errorText.isNotBlank()) {
              item {
                Text(
                  text = latestLog.errorText,
                  fontFamily = JetBrainsMonoFontFamily,
                  fontSize = 13.sp,
                  color = TerminalStderr
                )
              }
            }
          }
        } else {
          LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(3.dp)
          ) {
            items(lines) { line ->
              Text(
                text = line.text,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = if (line.isError) TerminalStderr else TerminalStdout
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun FilesTab(
  bot: BotEntity,
  files: List<ProjectFileItem>,
  hasStoragePermission: Boolean,
  onRefreshStoragePermission: () -> Unit,
  onOpenFile: (String) -> Unit,
  onImportFileClick: () -> Unit,
  onExportFileClick: (String) -> Unit
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    StoragePermissionCard(
      isGranted = hasStoragePermission,
      onRefreshPermission = onRefreshStoragePermission
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("ملفات المشروع المعزول", style = MaterialTheme.typography.titleMedium)
        Text(
          text = bot.projectPath,
          fontFamily = JetBrainsMonoFontFamily,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
      }
      OutlinedButton(onClick = onImportFileClick) {
        Icon(Icons.Rounded.FileUpload, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("استيراد ملف")
      }
    }

    LazyColumn(
      verticalArrangement = Arrangement.spacedBy(8.dp),
      contentPadding = PaddingValues(bottom = 24.dp)
    ) {
      items(files, key = { it.relativePath }) { item ->
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !item.isDirectory) { onOpenFile(item.relativePath) },
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(start = (14 + item.depth * 14).dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(
              imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
              contentDescription = null,
              tint = if (item.isDirectory) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(item.name, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleSmall)
              if (!item.isDirectory) {
                Text(
                  "${item.sizeBytes} bytes",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
            if (!item.isDirectory) {
              IconButton(onClick = { onExportFileClick(item.relativePath) }) {
                Icon(Icons.Rounded.FileDownload, contentDescription = "تصدير الملف")
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsTab(
  bot: BotEntity,
  onSaveSettings: (entryPoint: String, timeoutSeconds: Int, settingsJson: String) -> Unit,
  onDeleteBotClick: () -> Unit
) {
  var entryPoint by remember(bot.id, bot.entryPoint) { mutableStateOf(bot.entryPoint) }
  var timeoutStr by remember(bot.id, bot.timeoutSeconds) { mutableStateOf(bot.timeoutSeconds.toString()) }

  val envPairs = remember(bot.id, bot.settingsJson) {
    mutableStateListOf<Pair<String, String>>().apply {
      runCatching {
        val obj = JSONObject(bot.settingsJson)
        for (k in obj.keys()) {
          add(k to obj.optString(k, ""))
        }
      }
    }
  }

  var newKey by remember { mutableStateOf("") }
  var newVal by remember { mutableStateOf("") }

  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item {
      OutlinedTextField(
        value = entryPoint,
        onValueChange = { entryPoint = it },
        label = { Text("نقطة الدخول (Entry Point)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
      )
    }
    item {
      OutlinedTextField(
        value = timeoutStr,
        onValueChange = { timeoutStr = it.filter { ch -> ch.isDigit() } },
        label = { Text("الحد الأقصى للتشغيل بالثواني (5 - 3600)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
      )
    }

    item {
      Text("متغيرات وإعدادات الروبوت (os.environ)", style = MaterialTheme.typography.titleSmall)
      Text(
        "تُمرر هذه القيم إلى الروبوت عند التشغيل دون حفظ المفاتيح الحساسة داخل الأكواد.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }

    items(envPairs.size) { index ->
      val (k, v) = envPairs[index]
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedTextField(
          value = v,
          onValueChange = { updated -> envPairs[index] = k to updated },
          label = { Text(k, fontFamily = JetBrainsMonoFontFamily) },
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
        IconButton(onClick = { envPairs.removeAt(index) }) {
          Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف المتغير", tint = MaterialTheme.colorScheme.error)
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedTextField(
          value = newKey,
          onValueChange = { newKey = it },
          label = { Text("المفتاح (Key)") },
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
          value = newVal,
          onValueChange = { newVal = it },
          label = { Text("القيمة") },
          singleLine = true,
          modifier = Modifier.weight(1f)
        )
        IconButton(onClick = {
          if (newKey.isNotBlank()) {
            envPairs.add(newKey.trim() to newVal)
            newKey = ""
            newVal = ""
          }
        }) {
          Icon(Icons.Rounded.Add, contentDescription = "إضافة متغير")
        }
      }
    }

    item {
      Button(
        onClick = {
          val obj = JSONObject()
          envPairs.forEach { (k, v) -> if (k.isNotBlank()) obj.put(k.trim(), v) }
          val timeout = timeoutStr.toIntOrNull() ?: 120
          onSaveSettings(entryPoint, timeout, obj.toString())
        },
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
      ) {
        Icon(Icons.Rounded.Save, null)
        Spacer(Modifier.width(6.dp))
        Text("حفظ إعدادات الروبوت")
      }
    }

    item {
      OutlinedButton(
        onClick = onDeleteBotClick,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        modifier = Modifier
          .fillMaxWidth()
          .height(48.dp)
      ) {
        Icon(Icons.Rounded.DeleteOutline, null)
        Spacer(Modifier.width(6.dp))
        Text("حذف الروبوت وبياناته")
      }
    }
  }
}

@Composable
private fun LogsTab(
  logs: List<ExecutionLogEntity>,
  timeFormat: SimpleDateFormat,
  onClearLogs: () -> Unit
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text("سجل التشغيل (${logs.size})", style = MaterialTheme.typography.titleMedium)
      if (logs.isNotEmpty()) {
        TextButton(onClick = onClearLogs) {
          Text("مسح السجل")
        }
      }
    }

    if (logs.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("لا توجد عمليات تشغيل مسجلة بعد", color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else {
      LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(logs, key = { it.id }) { log ->
          Card(
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text(
                  text = when (log.status) {
                    "SUCCESS" -> "ناجح (Exit 0)"
                    "STOPPED" -> "تم الإيقاف"
                    "TIMEOUT" -> "انتهت المهلة"
                    "RUNNING" -> "قيد التشغيل"
                    else -> "خطأ (Exit ${log.exitCode})"
                  },
                  style = MaterialTheme.typography.titleSmall,
                  color = if (log.status == "SUCCESS") MaterialTheme.colorScheme.secondary
                  else if (log.status == "ERROR" || log.status == "TIMEOUT") MaterialTheme.colorScheme.error
                  else MaterialTheme.colorScheme.primary
                )
                Text(
                  text = "${timeFormat.format(Date(log.startedAt))} • ${log.durationMs} ms",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              val preview = (log.outputText + "\n" + log.errorText).trim().take(320)
              if (preview.isNotEmpty()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Text(
                    text = preview,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun BotDependenciesTab(
  report: BotDependencyReport?,
  isSyncing: Boolean,
  timeFormat: SimpleDateFormat,
  onScan: () -> Unit,
  onAutoInstall: () -> Unit,
  onClearLogs: () -> Unit
) {
  val requiredCount = report?.requiredCount ?: 0
  val installedList = report?.installedList.orEmpty()
  val missingList = report?.missingList.orEmpty()
  val depLogs = report?.logs.orEmpty()

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .testTag("bot_dependencies_tab"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    // KPI Summary Card
    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(
          modifier = Modifier.padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text("مكتبات كود الروبوت", style = MaterialTheme.typography.titleMedium)
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            DepStatChip("المطلوبة", requiredCount, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            DepStatChip("المثبتة", installedList.size, MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
            DepStatChip("غير المثبتة", missingList.size, MaterialTheme.colorScheme.error, Modifier.weight(1f))
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              onClick = onScan,
              enabled = !isSyncing,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .weight(1f)
                .testTag("scan_bot_deps_button")
            ) {
              Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(4.dp))
              Text("فحص الكود")
            }
            Button(
              onClick = onAutoInstall,
              enabled = !isSyncing && missingList.isNotEmpty(),
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .weight(1.4f)
                .testTag("auto_install_bot_deps_button")
            ) {
              if (isSyncing) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(6.dp))
                Text("جارٍ التثبيت...")
              } else {
                Icon(Icons.Rounded.AutoFixHigh, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("تثبيت النواقص تلقائياً")
              }
            }
          }
        }
      }
    }

    if (requiredCount == 0) {
      item {
        Card(
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Text(
            text = "لا يعتمد كود هذا الروبوت حالياً على مكتبات خارجية (يستخدم مكتبات Python 3.11 القياسية فقط).",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(14.dp)
          )
        }
      }
    }

    if (missingList.isNotEmpty()) {
      item {
        Text(
          text = "مكتبات مطلوبة وغير مثبتة (${missingList.size})",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.error
        )
      }
      items(missingList, key = { "missing_${it.packageName}" }) { dep ->
        DependencyItemCard(dep)
      }
    }

    if (installedList.isNotEmpty()) {
      item {
        Text(
          text = "مكتبات مطلوبة ومثبتة (${installedList.size})",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.secondary
        )
      }
      items(installedList, key = { "installed_${it.packageName}" }) { dep ->
        DependencyItemCard(dep)
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text("سجل التعرف والتثبيت (${depLogs.size})", style = MaterialTheme.typography.titleSmall)
        if (depLogs.isNotEmpty()) {
          TextButton(onClick = onClearLogs) {
            Text("مسح السجل")
          }
        }
      }
    }

    if (depLogs.isEmpty()) {
      item {
        Text(
          text = "لم يتم تسجيل عمليات تثبيت تلقائي بعد. عند تشغيل الروبوت يتم فحص وتثبيت النواقص تلقائياً وتوثيقها هنا.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    } else {
      items(depLogs, key = { it.id }) { entry ->
        DependencyLogCard(entry = entry, timeFormat = timeFormat)
      }
    }
  }
}

@Composable
private fun DepStatChip(
  label: String,
  count: Int,
  accent: androidx.compose.ui.graphics.Color,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = accent.copy(alpha = 0.14f)
  ) {
    Column(
      modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Text(count.toString(), style = MaterialTheme.typography.titleMedium, color = accent)
      Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}

@Composable
private fun DependencyItemCard(dep: BotDetectedDependency) {
  val (accent, icon) = when (dep.status) {
    BotDependencyStatus.INSTALLED, BotDependencyStatus.AUTO_INSTALLED ->
      MaterialTheme.colorScheme.secondary to Icons.Rounded.CheckCircle
    BotDependencyStatus.MISSING ->
      MaterialTheme.colorScheme.tertiary to Icons.Rounded.WarningAmber
    BotDependencyStatus.FAILED, BotDependencyStatus.INCOMPATIBLE ->
      MaterialTheme.colorScheme.error to Icons.Rounded.ErrorOutline
  }

  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(dep.packageName, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleSmall)
          if (!dep.installedVersion.isNullOrBlank()) {
            Text(
              text = "v${dep.installedVersion}",
              fontFamily = JetBrainsMonoFontFamily,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.secondary
            )
          }
        }
        Text(
          text = "استيراد: ${dep.importName} • المصدر: ${dep.sourceFiles.joinToString(", ")}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (dep.notes.isNotBlank()) {
          Text(
            text = dep.notes,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
      Surface(shape = RoundedCornerShape(8.dp), color = accent.copy(alpha = 0.15f)) {
        Text(
          text = dep.status.arabicLabel,
          style = MaterialTheme.typography.labelSmall,
          color = accent,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
      }
    }
  }
}

@Composable
private fun DependencyLogCard(
  entry: BotDependencyLogEntry,
  timeFormat: SimpleDateFormat
) {
  val accent = when (entry.status) {
    BotDependencyStatus.INSTALLED, BotDependencyStatus.AUTO_INSTALLED -> MaterialTheme.colorScheme.secondary
    BotDependencyStatus.MISSING -> MaterialTheme.colorScheme.tertiary
    BotDependencyStatus.FAILED, BotDependencyStatus.INCOMPATIBLE -> MaterialTheme.colorScheme.error
  }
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
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = "${entry.packageName} • ${entry.status.arabicLabel}",
          style = MaterialTheme.typography.titleSmall,
          color = accent
        )
        Text(
          text = timeFormat.format(Date(entry.timestamp)),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
      if (entry.source.isNotBlank()) {
        Text(
          text = "المصدر: ${entry.source} (${entry.importName})",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
      if (entry.message.isNotBlank()) {
        Text(
          text = entry.message,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
  }
}

