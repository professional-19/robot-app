package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.runtime.StoragePermissionHelper

@Composable
fun StoragePermissionCard(
  isGranted: Boolean,
  onRefreshPermission: () -> Unit,
  modifier: Modifier = Modifier,
  compact: Boolean = false
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        onRefreshPermission()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  val allFilesLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult()
  ) {
    onRefreshPermission()
  }

  val legacyLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions()
  ) {
    onRefreshPermission()
  }

  fun requestAccess() {
    if (StoragePermissionHelper.requiresAllFilesSettingsScreen()) {
      runCatching {
        allFilesLauncher.launch(StoragePermissionHelper.createAllFilesAccessIntent(context))
      }.onFailure {
        onRefreshPermission()
      }
    } else {
      legacyLauncher.launch(StoragePermissionHelper.legacyRuntimePermissions())
    }
  }

  val accent = if (isGranted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary

  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(
      containerColor = if (isGranted) MaterialTheme.colorScheme.surface
      else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)
    ),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
  ) {
    Column(
      modifier = Modifier.padding(if (compact) 12.dp else 14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(
          imageVector = if (isGranted) Icons.Rounded.VerifiedUser else Icons.Rounded.FolderShared,
          contentDescription = "صلاحية الوصول إلى الملفات",
          tint = accent,
          modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "صلاحية الوصول إلى ملفات الجهاز",
            style = MaterialTheme.typography.titleSmall
          )
          Text(
            text = if (isGranted) {
              "مفعّلة — يمكن للروبوتات قراءة وتعديل الملفات في ${StoragePermissionHelper.sharedStoragePath()}"
            } else {
              "مطلوبة إذا كان الروبوت يقرأ أو يعدّل ملفات الهاتف خارج مجلده المعزول"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = accent.copy(alpha = 0.16f)
        ) {
          Text(
            text = if (isGranted) "مفعّلة" else "مطلوبة",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
          )
        }
      }

      if (!isGranted) {
        Button(
          onClick = { requestAccess() },
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary
          ),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("grant_storage_permission_button")
        ) {
          Icon(Icons.Rounded.FolderShared, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("منح صلاحية الوصول إلى الملفات")
        }
      } else if (!compact) {
        OutlinedButton(
          onClick = { requestAccess() },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Text("إدارة صلاحية الملفات من إعدادات النظام")
        }
      }
    }
  }
}
