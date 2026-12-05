package com.example.runtime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

object StoragePermissionHelper {

  fun hasFileAccessPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
    } else {
      val readGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_EXTERNAL_STORAGE
      ) == PackageManager.PERMISSION_GRANTED
      val writeGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.WRITE_EXTERNAL_STORAGE
      ) == PackageManager.PERMISSION_GRANTED
      readGranted && writeGranted
    }
  }

  fun requiresAllFilesSettingsScreen(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

  fun legacyRuntimePermissions(): Array<String> = arrayOf(
    Manifest.permission.READ_EXTERNAL_STORAGE,
    Manifest.permission.WRITE_EXTERNAL_STORAGE
  )

  fun createAllFilesAccessIntent(context: Context): Intent {
    val pkgIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
      data = Uri.parse("package:${context.packageName}")
    }
    val fallbackIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
    val pm = context.packageManager
    return if (pkgIntent.resolveActivity(pm) != null) pkgIntent else fallbackIntent
  }

  fun sharedStoragePath(): String =
    runCatching { Environment.getExternalStorageDirectory()?.absolutePath }.getOrNull()
      ?: "/storage/emulated/0"
}
