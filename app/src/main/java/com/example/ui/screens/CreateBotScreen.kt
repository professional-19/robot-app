package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.BotIconKey
import com.example.data.model.BotLanguage
import com.example.data.templates.BotTemplateSpec
import com.example.data.templates.BotTemplates
import com.example.ui.components.BotIconBadge
import com.example.ui.components.toImageVector
import com.example.ui.theme.BotAccents
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateBotScreen(
  initialTemplateId: String? = null,
  onBack: () -> Unit,
  onCreateBot: (
    name: String,
    description: String,
    iconKey: BotIconKey,
    accentIndex: Int,
    language: BotLanguage,
    template: BotTemplateSpec
  ) -> Unit
) {
  BackHandler(onBack = onBack)

  val initialTemplate = remember(initialTemplateId) {
    if (initialTemplateId != null && initialTemplateId != BotTemplates.emptyProject.id) {
      BotTemplates.findById(initialTemplateId)
    } else null
  }

  var useTemplateMode by remember { mutableStateOf(initialTemplate != null) }
  var selectedTemplate by remember {
    mutableStateOf(initialTemplate ?: BotTemplates.readyTemplates.first())
  }
  var name by remember {
    mutableStateOf(initialTemplate?.titleArabic?.substringBefore(" —") ?: "")
  }
  var description by remember {
    mutableStateOf(initialTemplate?.subtitleArabic ?: "")
  }
  var selectedIcon by remember {
    mutableStateOf(initialTemplate?.iconKey ?: BotIconKey.ROBOT)
  }
  var selectedAccent by remember {
    mutableIntStateOf(initialTemplate?.accentIndex ?: 0)
  }
  var selectedLanguage by remember { mutableStateOf(BotLanguage.PYTHON_3_11) }
  var nameError by remember { mutableStateOf(false) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("إنشاء روبوت جديد") },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع")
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
      LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .widthIn(max = 720.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
      ) {
        item {
          OutlinedTextField(
            value = name,
            onValueChange = {
              name = it
              if (it.isNotBlank()) nameError = false
            },
            label = { Text("اسم الروبوت") },
            placeholder = { Text("مثال: مساعد البيانات المحلي") },
            isError = nameError,
            supportingText = if (nameError) {
              { Text("يرجى إدخال اسم الروبوت") }
            } else null,
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("create_bot_name_input")
          )
        }

        item {
          OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("وصف الروبوت") },
            placeholder = { Text("اشرح وظيفة الروبوت بإيجاز...") },
            minLines = 2,
            maxLines = 4,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("create_bot_desc_input")
          )
        }

        // Icon & Accent Picker
        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("اختر أيقونة ولون الروبوت", style = MaterialTheme.typography.titleSmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              items(BotIconKey.entries) { iconKey ->
                val isSelected = selectedIcon == iconKey
                Surface(
                  modifier = Modifier
                    .size(56.dp)
                    .clickable { selectedIcon = iconKey },
                  shape = RoundedCornerShape(14.dp),
                  color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                  border = BorderStroke(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                  )
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Icon(
                      imageVector = iconKey.toImageVector(),
                      contentDescription = iconKey.arabicLabel,
                      tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                }
              }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              itemsIndexed(BotAccents) { index, color ->
                Box(
                  modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                      width = if (selectedAccent == index) 3.dp else 0.dp,
                      color = MaterialTheme.colorScheme.onBackground,
                      shape = CircleShape
                    )
                    .clickable { selectedAccent = index },
                  contentAlignment = Alignment.Center
                ) {
                  if (selectedAccent == index) {
                    Icon(
                      Icons.Rounded.Check,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.onPrimary,
                      modifier = Modifier.size(18.dp)
                    )
                  }
                }
              }
            }
          }
        }

        // Language Selection
        item {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("لغة البرمجة المدعومة", style = MaterialTheme.typography.titleSmall)
            Card(
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column {
                  Text(selectedLanguage.displayName, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleSmall)
                  Text(
                    "محرك CPython 3.11 حقيقي مدمج محلياً",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
              }
            }
          }
        }

        // Empty vs Template Selector
        item {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("نوع المشروع", style = MaterialTheme.typography.titleSmall)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
              SegmentedButton(
                selected = !useTemplateMode,
                onClick = { useTemplateMode = false },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
              ) {
                Text("مشروع فارغ")
              }
              SegmentedButton(
                selected = useTemplateMode,
                onClick = { useTemplateMode = true },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
              ) {
                Text("قالب جاهز")
              }
            }
          }
        }

        if (useTemplateMode) {
          items(BotTemplates.readyTemplates, key = { it.id }) { tpl ->
            val isSelected = selectedTemplate.id == tpl.id
            Card(
              modifier = Modifier
                .fillMaxWidth()
                .clickable {
                  selectedTemplate = tpl
                  selectedIcon = tpl.iconKey
                  selectedAccent = tpl.accentIndex
                  if (name.isBlank()) name = tpl.titleArabic.substringBefore(" —")
                  if (description.isBlank()) description = tpl.subtitleArabic
                },
              shape = RoundedCornerShape(16.dp),
              colors = CardDefaults.cardColors(
                containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                else MaterialTheme.colorScheme.surface
              ),
              border = BorderStroke(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
              )
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
              ) {
                BotIconBadge(iconKey = tpl.iconKey, accentIndex = tpl.accentIndex, size = 44.dp)
                Column(modifier = Modifier.weight(1f)) {
                  Text(tpl.titleArabic, style = MaterialTheme.typography.titleSmall)
                  Text(
                    tpl.subtitleArabic,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                if (isSelected) {
                  Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
              }
            }
          }
        }

        item {
          Spacer(Modifier.height(6.dp))
          Button(
            onClick = {
              if (name.isBlank()) {
                nameError = true
                return@Button
              }
              val chosenTemplate = if (useTemplateMode) selectedTemplate else BotTemplates.emptyProject
              onCreateBot(
                name.trim(),
                description.trim(),
                selectedIcon,
                selectedAccent,
                selectedLanguage,
                chosenTemplate
              )
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp)
              .testTag("create_bot_submit_button")
          ) {
            Text("إنشاء الروبوت وتجهيز المجلد", style = MaterialTheme.typography.titleSmall)
          }
        }
      }
    }
  }
}
