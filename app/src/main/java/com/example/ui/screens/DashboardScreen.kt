package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aistudio.botfactory.qzxvkp.R
import com.example.data.db.BotEntity
import com.example.data.model.BotIconKey
import com.example.data.model.BotLanguage
import com.example.data.model.BotStatus
import com.example.data.model.LiveExecutionState
import com.example.ui.components.BotIconBadge
import com.example.ui.components.StoragePermissionCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.viewmodel.DashboardStats

private enum class StatusFilter(val label: String) {
  ALL("الكل"),
  RUNNING("نشط"),
  STOPPED("متوقف"),
  ERROR("أخطاء")
}

@Composable
fun DashboardScreen(
  bots: List<BotEntity>,
  recentBots: List<BotEntity>,
  stats: DashboardStats,
  liveStates: Map<String, LiveExecutionState>,
  isDarkTheme: Boolean,
  pythonVersion: String,
  hasStoragePermission: Boolean,
  onRefreshStoragePermission: () -> Unit,
  onToggleTheme: (Boolean) -> Unit,
  onCreateBotClick: () -> Unit,
  onImportZipClick: () -> Unit,
  onOpenBotConsole: (String) -> Unit,
  onOpenCodeEditor: (String) -> Unit,
  onRunBot: (BotEntity) -> Unit,
  onStopBot: (String) -> Unit,
  onDuplicateBot: (BotEntity) -> Unit,
  onRenameBot: (String, String) -> Unit,
  onExportZip: (BotEntity) -> Unit,
  onDeleteBot: (BotEntity) -> Unit,
  onTrustAndRunBot: (BotEntity) -> Unit,
  modifier: Modifier = Modifier
) {
  var searchQuery by remember { mutableStateOf("") }
  var selectedFilter by remember { mutableStateOf(StatusFilter.ALL) }
  var renameTarget by remember { mutableStateOf<BotEntity?>(null) }
  var renameText by remember { mutableStateOf("") }
  var deleteTarget by remember { mutableStateOf<BotEntity?>(null) }
  var untrustedWarningTarget by remember { mutableStateOf<BotEntity?>(null) }

  val filteredBots = remember(bots, searchQuery, selectedFilter, liveStates) {
    bots.filter { bot ->
      val isRunning = liveStates[bot.id]?.isRunning == true || bot.status == BotStatus.RUNNING.code
      val effectiveStatus = if (isRunning) BotStatus.RUNNING else BotStatus.fromCode(bot.status)
      val matchesFilter = when (selectedFilter) {
        StatusFilter.ALL -> true
        StatusFilter.RUNNING -> effectiveStatus == BotStatus.RUNNING
        StatusFilter.STOPPED -> effectiveStatus != BotStatus.RUNNING
        StatusFilter.ERROR -> effectiveStatus == BotStatus.ERROR
      }
      val q = searchQuery.trim()
      val matchesQuery = q.isEmpty() ||
        bot.name.contains(q, ignoreCase = true) ||
        bot.description.contains(q, ignoreCase = true)
      matchesFilter && matchesQuery
    }
  }

  Box(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter
  ) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .widthIn(max = 840.dp),
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
      // Top Header
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Bot Factory",
              style = MaterialTheme.typography.displaySmall,
              color = MaterialTheme.colorScheme.onBackground
            )
            Text(
              text = "محرك Python $pythonVersion المحلي • تشغيل فوري بدون سيرفر",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(
              onClick = onImportZipClick,
              modifier = Modifier.testTag("import_zip_button")
            ) {
              Icon(
                imageVector = Icons.Rounded.FileUpload,
                contentDescription = "استيراد مشروع ZIP",
                tint = MaterialTheme.colorScheme.primary
              )
            }
            IconButton(
              onClick = { onToggleTheme(!isDarkTheme) },
              modifier = Modifier.testTag("theme_toggle_button")
            ) {
              Icon(
                imageVector = if (isDarkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = "تبديل المظهر",
                tint = MaterialTheme.colorScheme.onBackground
              )
            }
          }
        }
      }

      // KPI Stats Row
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          StatCard(
            title = "إجمالي الروبوتات",
            value = stats.totalBots.toString(),
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
          )
          StatCard(
            title = "النشطة",
            value = stats.activeBots.toString(),
            accent = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.weight(1f)
          )
          StatCard(
            title = "المتوقفة",
            value = stats.stoppedBots.toString(),
            accent = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.weight(1f)
          )
        }
      }

      // Quick Actions Row
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Button(
            onClick = onCreateBotClick,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
              .testTag("dashboard_create_bot_button"),
            shape = RoundedCornerShape(14.dp)
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("إنشاء روبوت جديد", style = MaterialTheme.typography.labelLarge)
          }
          OutlinedButton(
            onClick = onImportZipClick,
            modifier = Modifier
              .height(48.dp)
              .testTag("dashboard_import_zip_button"),
            shape = RoundedCornerShape(14.dp)
          ) {
            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("استيراد ZIP")
          }
        }
      }

      if (!hasStoragePermission) {
        item {
          StoragePermissionCard(
            isGranted = false,
            onRefreshPermission = onRefreshStoragePermission,
            compact = true
          )
        }
      }

      // Recent Bots Carousel
      if (recentBots.any { it.lastRunAt != null }) {
        val used = recentBots.filter { it.lastRunAt != null }
        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
              text = "آخر الروبوتات المستخدمة",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onBackground
            )
            LazyRow(
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              items(used, key = { "recent_${it.id}" }) { bot ->
                val isRunning = liveStates[bot.id]?.isRunning == true
                RecentBotChipCard(
                  bot = bot,
                  isRunning = isRunning,
                  onClick = { onOpenBotConsole(bot.id) }
                )
              }
            }
          }
        }
      }

      // Search & Filter Bar
      if (bots.isNotEmpty()) {
        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
              value = searchQuery,
              onValueChange = { searchQuery = it },
              placeholder = { Text("ابحث عن روبوت بالاسم أو الوصف...") },
              leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("dashboard_search_input")
            )
            Row(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.fillMaxWidth()
            ) {
              StatusFilter.entries.forEach { filter ->
                FilterChip(
                  selected = selectedFilter == filter,
                  onClick = { selectedFilter = filter },
                  label = { Text(filter.label) }
                )
              }
            }
          }
        }
      }

      // Section Title or Empty State
      if (bots.isEmpty()) {
        item {
          EmptyBotsHeroCard(
            onCreateClick = onCreateBotClick,
            onImportClick = onImportZipClick
          )
        }
      } else {
        item {
          Text(
            text = "جميع الروبوتات (${filteredBots.size})",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
          )
        }

        if (filteredBots.isEmpty()) {
          item {
            Card(
              modifier = Modifier.fillMaxWidth(),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
              ) {
                Text("لا توجد روبوتات مطابقة لنتيجة البحث", style = MaterialTheme.typography.titleSmall)
              }
            }
          }
        } else {
          items(filteredBots, key = { it.id }) { bot ->
            val live = liveStates[bot.id]
            val isRunning = live?.isRunning == true || bot.status == BotStatus.RUNNING.code
            BotCard(
              bot = bot,
              isRunning = isRunning,
              onOpenConsole = { onOpenBotConsole(bot.id) },
              onEditCode = { onOpenCodeEditor(bot.id) },
              onRunOrStop = {
                if (isRunning) {
                  onStopBot(bot.id)
                } else if (bot.isImported && !bot.isTrusted) {
                  untrustedWarningTarget = bot
                } else {
                  onRunBot(bot)
                }
              },
              onDuplicate = { onDuplicateBot(bot) },
              onRename = {
                renameTarget = bot
                renameText = bot.name
              },
              onExportZip = { onExportZip(bot) },
              onDelete = { deleteTarget = bot }
            )
          }
        }
      }

      item { Spacer(Modifier.height(24.dp)) }
    }
  }

  // Rename Dialog
  renameTarget?.let { target ->
    AlertDialog(
      onDismissRequest = { renameTarget = null },
      title = { Text("إعادة تسمية الروبوت") },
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
        Button(
          onClick = {
            if (renameText.isNotBlank()) {
              onRenameBot(target.id, renameText)
              renameTarget = null
            }
          }
        ) { Text("حفظ") }
      },
      dismissButton = {
        TextButton(onClick = { renameTarget = null }) { Text("إلغاء") }
      }
    )
  }

  // Delete Confirmation Dialog
  deleteTarget?.let { target ->
    AlertDialog(
      onDismissRequest = { deleteTarget = null },
      title = { Text("حذف الروبوت نهائياً؟") },
      text = {
        Text("سيتم حذف \"${target.name}\" وجميع ملفاته وسجلات التشغيل الخاصة به من الجهاز ولا يمكن التراجع.")
      },
      confirmButton = {
        Button(
          onClick = {
            onDeleteBot(target)
            deleteTarget = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) { Text("حذف") }
      },
      dismissButton = {
        TextButton(onClick = { deleteTarget = null }) { Text("إلغاء") }
      }
    )
  }

  // Untrusted Imported ZIP Security Warning Dialog
  untrustedWarningTarget?.let { target ->
    AlertDialog(
      onDismissRequest = { untrustedWarningTarget = null },
      icon = {
        Icon(
          Icons.Rounded.Shield,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.size(32.dp)
        )
      },
      title = { Text("تنبيه أمني لمشروع مستورد") },
      text = {
        Text(
          "تم استيراد الروبوت \"${target.name}\" من ملف ZIP خارجي ولم يُراجع بعد. يُنصح بفحص ملف (${target.entryPoint}) قبل التشغيل. هل تثق بهذا الكود وتريد تشغيله الآن؟"
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onTrustAndRunBot(target)
            untrustedWarningTarget = null
          }
        ) { Text("موثوق — تشغيل الآن") }
      },
      dismissButton = {
        TextButton(
          onClick = {
            onOpenCodeEditor(target.id)
            untrustedWarningTarget = null
          }
        ) { Text("مراجعة الكود أولاً") }
      }
    )
  }
}

@Composable
private fun StatCard(
  title: String,
  value: String,
  accent: Color,
  modifier: Modifier = Modifier
) {
  Card(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
      Box(
        modifier = Modifier
          .size(8.dp)
          .clip(CircleShape)
          .background(accent)
      )
      Text(
        text = value,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
      )
      Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

@Composable
private fun RecentBotChipCard(
  bot: BotEntity,
  isRunning: Boolean,
  onClick: () -> Unit
) {
  Card(
    modifier = Modifier
      .width(185.dp)
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      1.dp,
      if (isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
    )
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      BotIconBadge(
        iconKey = BotIconKey.fromKey(bot.iconKey),
        accentIndex = bot.accentIndex,
        size = 38.dp
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = bot.name,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = if (isRunning) "يعمل الآن" else BotStatus.fromCode(bot.status).arabicLabel,
          style = MaterialTheme.typography.labelSmall,
          color = if (isRunning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
  }
}

@Composable
private fun BotCard(
  bot: BotEntity,
  isRunning: Boolean,
  onOpenConsole: () -> Unit,
  onEditCode: () -> Unit,
  onRunOrStop: () -> Unit,
  onDuplicate: () -> Unit,
  onRename: () -> Unit,
  onExportZip: () -> Unit,
  onDelete: () -> Unit
) {
  var menuExpanded by remember { mutableStateOf(false) }
  val status = if (isRunning) BotStatus.RUNNING else BotStatus.fromCode(bot.status)
  val statusColor by animateColorAsState(
    targetValue = when (status) {
      BotStatus.RUNNING -> MaterialTheme.colorScheme.secondary
      BotStatus.ERROR -> MaterialTheme.colorScheme.error
      BotStatus.STOPPED -> MaterialTheme.colorScheme.tertiary
      BotStatus.IDLE -> MaterialTheme.colorScheme.primary
    },
    label = "bot_status_color"
  )

  Card(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onOpenConsole)
      .testTag("bot_card_${bot.id}"),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      width = if (isRunning) 1.5.dp else 1.dp,
      color = if (isRunning) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
      else MaterialTheme.colorScheme.outlineVariant
    )
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        BotIconBadge(
          iconKey = BotIconKey.fromKey(bot.iconKey),
          accentIndex = bot.accentIndex,
          size = 48.dp
        )
        Column(modifier = Modifier.weight(1f)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Text(
              text = bot.name,
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f, fill = false)
            )
            if (bot.isImported && !bot.isTrusted) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
              ) {
                Text(
                  text = "مستورد",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.tertiary,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
              }
            }
          }
          Text(
            text = bot.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
          )
        }
        Box {
          IconButton(
            onClick = { menuExpanded = true },
            modifier = Modifier.testTag("bot_menu_${bot.id}")
          ) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "إجراءات الروبوت")
          }
          DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
          ) {
            DropdownMenuItem(
              text = { Text("لوحة التشغيل والطرفية") },
              leadingIcon = { Icon(Icons.Rounded.Terminal, null) },
              onClick = {
                menuExpanded = false
                onOpenConsole()
              }
            )
            DropdownMenuItem(
              text = { Text("تعديل الأكواد") },
              leadingIcon = { Icon(Icons.Rounded.Code, null) },
              onClick = {
                menuExpanded = false
                onEditCode()
              }
            )
            DropdownMenuItem(
              text = { Text("نسخ الروبوت") },
              leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
              onClick = {
                menuExpanded = false
                onDuplicate()
              }
            )
            DropdownMenuItem(
              text = { Text("إعادة تسمية") },
              leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
              onClick = {
                menuExpanded = false
                onRename()
              }
            )
            DropdownMenuItem(
              text = { Text("تصدير إلى ZIP") },
              leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
              onClick = {
                menuExpanded = false
                onExportZip()
              }
            )
            DropdownMenuItem(
              text = { Text("حذف", color = MaterialTheme.colorScheme.error) },
              leadingIcon = {
                Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error)
              },
              onClick = {
                menuExpanded = false
                onDelete()
              }
            )
          }
        }
      }

      // Metadata Badges + Run Button
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant
          ) {
            Text(
              text = BotLanguage.fromCode(bot.language).displayName,
              fontFamily = JetBrainsMonoFontFamily,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
          }
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = statusColor.copy(alpha = 0.14f)
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Box(
                modifier = Modifier
                  .size(7.dp)
                  .clip(CircleShape)
                  .background(statusColor)
              )
              Text(
                text = status.arabicLabel,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor
              )
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          IconButton(
            onClick = onEditCode,
            modifier = Modifier
              .size(40.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(MaterialTheme.colorScheme.surfaceVariant)
          ) {
            Icon(
              Icons.Rounded.Code,
              contentDescription = "تعديل الكود",
              modifier = Modifier.size(18.dp),
              tint = MaterialTheme.colorScheme.onSurface
            )
          }
          Button(
            onClick = onRunOrStop,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
            modifier = Modifier
              .height(40.dp)
              .testTag("run_stop_bot_${bot.id}"),
            colors = ButtonDefaults.buttonColors(
              containerColor = if (isRunning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
          ) {
            Icon(
              imageVector = if (isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
              contentDescription = null,
              modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = if (isRunning) "إيقاف" else "تشغيل",
              style = MaterialTheme.typography.labelMedium
            )
          }
        }
      }
    }
  }
}

@Composable
private fun EmptyBotsHeroCard(
  onCreateClick: () -> Unit,
  onImportClick: () -> Unit
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(175.dp)
      ) {
        Image(
          painter = painterResource(id = R.drawable.img_bot_studio_hero_1796417415326),
          contentDescription = "Bot Factory Studio",
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize()
        )
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.verticalGradient(
                colors = listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
              )
            )
        )
      }
      Column(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = "ابدأ مصنع الروبوتات الخاص بك",
          style = MaterialTheme.typography.headlineSmall
        )
        Text(
          text = "لا توجد روبوتات حتى الآن. أنشئ روبوتاً جديداً باستخدام محرر Python المدمج، أو اختر من 6 قوالب عملية جاهزة للتشغيل، أو استورد مشروع ZIP.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Button(
            onClick = onCreateClick,
            modifier = Modifier
              .weight(1f)
              .height(48.dp)
          ) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(6.dp))
            Text("إنشاء أول روبوت")
          }
          OutlinedButton(
            onClick = onImportClick,
            modifier = Modifier.height(48.dp)
          ) {
            Text("استيراد ZIP")
          }
        }
      }
    }
  }
}
