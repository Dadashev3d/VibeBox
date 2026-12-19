package com.metrolist.android.ui.update

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.metrolist.android.BuildConfig
import com.metrolist.shared.settings.Settings

/** Asks once for the notification permission, without it a new version cannot be announced while the app is closed. */
@Composable
fun UpdateNotificationPermission() {
    if (!BuildConfig.UPDATER_ENABLED || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val preferences = context.getSharedPreferences("vibebox_updates", Context.MODE_PRIVATE)
        val granted =
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted || !Settings.shared.updateNotifications || preferences.getBoolean("permission_asked", false)) return@LaunchedEffect
        preferences.edit { putBoolean("permission_asked", true) }
        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
