package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import com.example.data.db.BotEntity
import com.example.data.model.BotDependencyReport
import com.example.data.model.ProjectFileItem
import com.example.ui.components.PythonSyntaxTransformation
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TerminalBg
import com.example.ui.theme.TerminalBorder
import com.example.ui.theme.TerminalGutterBg
import com.example.ui.theme.TerminalLineNumber
import com.example.ui.theme.TerminalStdout
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeEditorScreen(
  bot: BotEntity,
  initialFilePath: String?,
  isAutoSaveEnabled: Boolean,
  dependencyReport: BotDependencyReport? = null,
  isDepsSyncing: Boolean = false,
  onScanDependencies: (BotEntity) -> Unit = {},
  onAutoInstallDependencies: (BotEntity) -> Unit = {},
  onToggleAutoSave: (Boolean) -> Unit,
  onListFiles: suspend (BotEntity) -> List<ProjectFileItem>,
  onReadFile: suspend (BotEntity, String) -> String,
  onWriteFile: suspend (BotEntity, String, String) -> Unit,
  onCreateFile: suspend (BotEntity, String) -> Boolean,
  onCreateDir: suspend (BotEntity, String) -> Boolean,
  onDeleteEntry: suspend (BotEntity, String) -> Boolean,
  onRenameEntry: suspend (BotEntity, String, String) -> String?,
  onImportFile: suspend (BotEntity, Uri) -> String,
  onExportFile: suspend (BotEntity, String, Uri) -> Unit,
  onRunBot: (BotEntity) -> Unit,
  onBack: () -> Unit
) {
  BackHandler(onBack = onBack)

  val scope = rememberCoroutineScope()
  val clipboard = LocalClipboardManager.current

  var files by remember { mutableStateOf<List<ProjectFileItem>>(emptyList()) }
  var activeFilePath by remember { mutableStateOf(initialFilePath ?: bot.entryPoint) }
  var textValue by remember { mutableStateOf(TextFieldValue("")) }
  var isDirty by remember { mutableStateOf(false) }
  var statusMessage by remember { mutableStateOf<String?>(null) }

  var showSearchBar by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var showFilesSheet by remember { mutableStateOf(false) }
  var showNewFileDialog by remember { mutableStateOf(false) }
  var showNewFolderDialog by remember { mutableStateOf(false) }
  var newEntryName by remember { mutableStateOf("") }
  var renameTarget by remember { mutableStateOf<ProjectFileItem?>(null) }
  var renameText by remember { mutableStateOf("") }

  val undoStack = remember { mutableStateListOf<String>() }

  fun pushUndoSnapshot(prevText: String) {
    if (undoStack.lastOrNull() != prevText) {
      if (undoStack.size >= 30) undoStack.removeAt(0)
      undoStack.add(prevText)
    }
  }

  suspend fun reloadFilesAndOpen(pathToOpen: String) {
    val list = onListFiles(bot)
    files = list
    val target = if (list.any { !it.isDirectory && it.relativePath == pathToOpen }) {
      pathToOpen
    } else {
      list.firstOrNull { !it.isDirectory }?.relativePath ?: bot.entryPoint
    }
    activeFilePath = target
    val content = onReadFile(bot, target)
    textValue = TextFieldValue(content)
    undoStack.clear()
    isDirty = false
  }

  LaunchedEffect(bot.id, initialFilePath) {
    reloadFilesAndOpen(initialFilePath ?: bot.entryPoint)
    onScanDependencies(bot)
  }

  // Debounced auto-save
  LaunchedEffect(textValue.text, isDirty, isAutoSaveEnabled, activeFilePath) {
    if (isAutoSaveEnabled && isDirty && activeFilePath.isNotBlank()) {
      delay(1100L)
      onWriteFile(bot, activeFilePath, textValue.text)
      isDirty = false
      statusMessage = "تم الحفظ تلقائياً"
      onScanDependencies(bot)
    }
  }

  val importFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri ->
    if (uri != null) {
      scope.launch {
        runCatching { onImportFile(bot, uri) }
          .onSuccess { rel ->
            reloadFilesAndOpen(rel)
            statusMessage = "تم استيراد $rel"
          }
          .onFailure { statusMessage = "فشل استيراد الملف" }
      }
    }
  }

  val exportFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("text/plain")
  ) { uri ->
    if (uri != null) {
      scope.launch {
        onWriteFile(bot, activeFilePath, textValue.text)
        runCatching { onExportFile(bot, activeFilePath, uri) }
          .onSuccess { statusMessage = "تم تصدير $activeFilePath" }
          .onFailure { statusMessage = "فشل التصدير" }
      }
    }
  }

  val matchCount = remember(textValue.text, searchQuery) {
    if (searchQuery.isBlank()) 0
    else Regex.escape(searchQuery).toRegex(RegexOption.IGNORE_CASE).findAll(textValue.text).count()
  }

  val lineCount = remember(textValue.text) {
    (textValue.text.count { it == '\n' } + 1).coerceAtLeast(1)
  }

  fun insertSnippet(snippet: String) {
    pushUndoSnapshot(textValue.text)
    val sel = textValue.selection
    val start = minOf(sel.start, sel.end)
    val end = maxOf(sel.start, sel.end)
    val updated = textValue.text.substring(0, start) + snippet + textValue.text.substring(end)
    textValue = TextFieldValue(
      text = updated,
      selection = TextRange(start + snippet.length)
    )
    isDirty = true
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = activeFilePath,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              if (isDirty) {
                Text("●", color = MaterialTheme.colorScheme.tertiary)
              }
            }
            Text(
              text = statusMessage ?: bot.name,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        },
        navigationIcon = {
          IconButton(
            onClick = {
              scope.launch {
                if (isDirty) onWriteFile(bot, activeFilePath, textValue.text)
                onBack()
              }
            }
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
          }
        },
        actions = {
          IconButton(
            onClick = { showSearchBar = !showSearchBar },
            modifier = Modifier.testTag("editor_search_toggle")
          ) {
            Icon(Icons.Rounded.Search, contentDescription = "بحث في الكود")
          }
          IconButton(
            onClick = { showFilesSheet = true },
            modifier = Modifier.testTag("editor_files_button")
          ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = "ملفات المشروع")
          }
          IconButton(
            onClick = {
              scope.launch {
                onWriteFile(bot, activeFilePath, textValue.text)
                isDirty = false
                statusMessage = "تم الحفظ يدوياً"
                onScanDependencies(bot)
              }
            },
            modifier = Modifier.testTag("editor_save_button")
          ) {
            Icon(Icons.Rounded.Save, contentDescription = "حفظ")
          }
          IconButton(
            onClick = {
              scope.launch {
                onWriteFile(bot, activeFilePath, textValue.text)
                isDirty = false
                onRunBot(bot)
              }
            },
            modifier = Modifier.testTag("editor_run_button")
          ) {
            Icon(
              Icons.Rounded.PlayArrow,
              contentDescription = "تشغيل الروبوت",
              tint = MaterialTheme.colorScheme.secondary
            )
          }
        }
      )
    }
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .imePadding()
    ) {
      // Auto-save & Open Files Tabs Strip
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .background(MaterialTheme.colorScheme.surface)
          .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        LazyRow(
          modifier = Modifier.weight(1f),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          items(files.filter { !it.isDirectory }, key = { it.relativePath }) { file ->
            val selected = file.relativePath == activeFilePath
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = if (selected) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.surfaceVariant,
              modifier = Modifier.clickable {
                scope.launch {
                  if (isDirty) onWriteFile(bot, activeFilePath, textValue.text)
                  activeFilePath = file.relativePath
                  textValue = TextFieldValue(onReadFile(bot, file.relativePath))
                  undoStack.clear()
                  isDirty = false
                }
              }
            ) {
              Text(
                text = file.name,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
              )
            }
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.padding(start = 8.dp)
        ) {
          Text("حفظ تلقائي", style = MaterialTheme.typography.labelSmall)
          Switch(
            checked = isAutoSaveEnabled,
            onCheckedChange = onToggleAutoSave
          )
        }
      }

      // Detected Code Libraries Strip
      if (dependencyReport != null && dependencyReport.requiredCount > 0) {
        val missing = dependencyReport.missingList
        val stripBg = if (missing.isNotEmpty()) {
          MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
        } else {
          MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f)
        }
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(stripBg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Icon(
            imageVector = if (missing.isNotEmpty()) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = if (missing.isNotEmpty()) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
            modifier = Modifier.size(16.dp)
          )
          Text(
            text = if (missing.isNotEmpty()) {
              "نواقص في الكود (${missing.size}): ${missing.joinToString(", ") { it.packageName }}"
            } else {
              "مكتبات الكود (${dependencyReport.installedCount}/${dependencyReport.requiredCount}) مثبتة وجاهزة"
            },
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
          )
          if (missing.isNotEmpty()) {
            TextButton(
              onClick = { onAutoInstallDependencies(bot) },
              enabled = !isDepsSyncing,
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
              modifier = Modifier.testTag("editor_auto_install_deps_button")
            ) {
              if (isDepsSyncing) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
              } else {
                Icon(Icons.Rounded.AutoFixHigh, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("تثبيت تلقائي")
              }
            }
          }
        }
      }

      // Search Bar
      AnimatedVisibility(visible = showSearchBar) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("بحث داخل الملف...") },
            singleLine = true,
            modifier = Modifier
              .weight(1f)
              .testTag("editor_search_input")
          )
          Text(
            text = if (searchQuery.isBlank()) "" else "$matchCount نتيجة",
            style = MaterialTheme.typography.labelSmall
          )
          IconButton(onClick = {
            searchQuery = ""
            showSearchBar = false
          }) {
            Icon(Icons.Rounded.Close, contentDescription = "إغلاق البحث")
          }
        }
      }

      // Code Editor Area (Explicitly LTR!)
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        val vScroll = rememberScrollState()
        val hScroll = rememberScrollState()
        val syntaxTransform = remember(searchQuery) {
          PythonSyntaxTransformation(searchQuery = searchQuery)
        }

        Row(
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .background(TerminalBg)
            .verticalScroll(vScroll)
        ) {
          // Line Numbers Gutter
          Column(
            modifier = Modifier
              .background(TerminalGutterBg)
              .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.End
          ) {
            for (line in 1..lineCount) {
              Text(
                text = line.toString(),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = TerminalLineNumber
              )
            }
          }

          Box(
            modifier = Modifier
              .fillMaxHeight()
              .weight(1f)
              .horizontalScroll(hScroll)
              .padding(horizontal = 10.dp, vertical = 12.dp)
          ) {
            BasicTextField(
              value = textValue,
              onValueChange = { newVal ->
                if (newVal.text != textValue.text) {
                  pushUndoSnapshot(textValue.text)
                  isDirty = true
                }
                textValue = newVal
              },
              textStyle = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = TerminalStdout
              ),
              cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
              visualTransformation = syntaxTransform,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("code_editor_textfield")
            )
          }
        }
      }

      // Quick Mobile Coding Bar (Symbols + Copy/Paste/Undo)
      HorizontalDivider(color = TerminalBorder)
      CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        LazyRow(
          modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          item {
            IconButton(
              onClick = {
                if (undoStack.isNotEmpty()) {
                  val last = undoStack.removeAt(undoStack.lastIndex)
                  textValue = TextFieldValue(last, selection = TextRange(last.length))
                  isDirty = true
                }
              },
              modifier = Modifier.size(36.dp)
            ) {
              Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "تراجع", modifier = Modifier.size(18.dp))
            }
          }
          item {
            IconButton(
              onClick = {
                clipboard.setText(AnnotatedString(textValue.text))
                statusMessage = "تم نسخ الكود"
              },
              modifier = Modifier.size(36.dp)
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = "نسخ الكود", modifier = Modifier.size(18.dp))
            }
          }
          item {
            IconButton(
              onClick = {
                clipboard.getText()?.text?.let { insertSnippet(it) }
              },
              modifier = Modifier.size(36.dp)
            ) {
              Icon(Icons.Rounded.ContentPaste, contentDescription = "لصق", modifier = Modifier.size(18.dp))
            }
          }
          val tokens = listOf(
            "TAB" to "    ",
            ":" to ":",
            "()" to "()",
            "[]" to "[]",
            "{}" to "{}",
            "\"" to "\"\"",
            "#" to "# ",
            "=" to " = ",
            "def" to "def name():\n    ",
            "print" to "print()"
          )
          items(tokens) { (label, snippet) ->
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              modifier = Modifier.clickable { insertSnippet(snippet) }
            ) {
              Text(
                text = label,
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
              )
            }
          }
        }
      }
    }
  }

  // Project Files & Folders Management Sheet
  if (showFilesSheet) {
    ModalBottomSheet(onDismissRequest = { showFilesSheet = false }) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text("ملفات ومجلدات المشروع", style = MaterialTheme.typography.titleMedium)

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Button(
            onClick = {
              newEntryName = ""
              showNewFileDialog = true
            },
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp)
          ) {
            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("ملف جديد", style = MaterialTheme.typography.labelMedium)
          }
          Button(
            onClick = {
              newEntryName = ""
              showNewFolderDialog = true
            },
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp)
          ) {
            Icon(Icons.Rounded.CreateNewFolder, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("مجلد", style = MaterialTheme.typography.labelMedium)
          }
          IconButton(onClick = { importFileLauncher.launch(arrayOf("*/*")) }) {
            Icon(Icons.Rounded.FileUpload, contentDescription = "استيراد ملف")
          }
          IconButton(onClick = { exportFileLauncher.launch(activeFilePath.substringAfterLast('/')) }) {
            Icon(Icons.Rounded.FileDownload, contentDescription = "تصدير الملف الحالي")
          }
        }

        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .height(340.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          items(files, key = { it.relativePath }) { item ->
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = if (item.relativePath == activeFilePath) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
              } else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
              modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !item.isDirectory) {
                  scope.launch {
                    if (isDirty) onWriteFile(bot, activeFilePath, textValue.text)
                    activeFilePath = item.relativePath
                    textValue = TextFieldValue(onReadFile(bot, item.relativePath))
                    undoStack.clear()
                    isDirty = false
                    showFilesSheet = false
                  }
                }
            ) {
              Row(
                modifier = Modifier
                  .padding(start = (12 + item.depth * 14).dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(
                  imageVector = if (item.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Description,
                  contentDescription = null,
                  tint = if (item.isDirectory) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = item.name,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodyMedium
                  )
                  if (!item.isDirectory) {
                    Text(
                      text = "${item.sizeBytes} bytes",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                }
                IconButton(onClick = {
                  renameTarget = item
                  renameText = item.name
                }) {
                  Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = "إعادة تسمية", modifier = Modifier.size(18.dp))
                }
                if (item.relativePath != bot.entryPoint) {
                  IconButton(onClick = {
                    scope.launch {
                      onDeleteEntry(bot, item.relativePath)
                      files = onListFiles(bot)
                      if (activeFilePath == item.relativePath) {
                        reloadFilesAndOpen(bot.entryPoint)
                      }
                    }
                  }) {
                    Icon(
                      Icons.Rounded.DeleteOutline,
                      contentDescription = "حذف",
                      tint = MaterialTheme.colorScheme.error,
                      modifier = Modifier.size(18.dp)
                    )
                  }
                }
              }
            }
          }
        }
        Spacer(Modifier.height(16.dp))
      }
    }
  }

  // New File Dialog
  if (showNewFileDialog) {
    AlertDialog(
      onDismissRequest = { showNewFileDialog = false },
      title = { Text("إنشاء ملف جديد") },
      text = {
        OutlinedTextField(
          value = newEntryName,
          onValueChange = { newEntryName = it },
          label = { Text("المسار النسبي (مثال: utils.py)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(onClick = {
          val rel = newEntryName.trim()
          if (rel.isNotEmpty()) {
            scope.launch {
              onCreateFile(bot, rel)
              reloadFilesAndOpen(rel)
              showNewFileDialog = false
              showFilesSheet = false
            }
          }
        }) { Text("إنشاء") }
      },
      dismissButton = {
        TextButton(onClick = { showNewFileDialog = false }) { Text("إلغاء") }
      }
    )
  }

  // New Folder Dialog
  if (showNewFolderDialog) {
    AlertDialog(
      onDismissRequest = { showNewFolderDialog = false },
      title = { Text("إنشاء مجلد جديد") },
      text = {
        OutlinedTextField(
          value = newEntryName,
          onValueChange = { newEntryName = it },
          label = { Text("اسم المجلد (مثال: helpers)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(onClick = {
          val rel = newEntryName.trim()
          if (rel.isNotEmpty()) {
            scope.launch {
              onCreateDir(bot, rel)
              files = onListFiles(bot)
              showNewFolderDialog = false
            }
          }
        }) { Text("إنشاء") }
      },
      dismissButton = {
        TextButton(onClick = { showNewFolderDialog = false }) { Text("إلغاء") }
      }
    )
  }

  // Rename Entry Dialog
  renameTarget?.let { target ->
    AlertDialog(
      onDismissRequest = { renameTarget = null },
      title = { Text("إعادة تسمية ${target.name}") },
      text = {
        OutlinedTextField(
          value = renameText,
          onValueChange = { renameText = it },
          label = { Text("الاسم الجديد") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(onClick = {
          scope.launch {
            val newRel = onRenameEntry(bot, target.relativePath, renameText)
            if (newRel != null) {
              files = onListFiles(bot)
              if (activeFilePath == target.relativePath) activeFilePath = newRel
            }
            renameTarget = null
          }
        }) { Text("تطبيق") }
      },
      dismissButton = {
        TextButton(onClick = { renameTarget = null }) { Text("إلغاء") }
      }
    )
  }
}
