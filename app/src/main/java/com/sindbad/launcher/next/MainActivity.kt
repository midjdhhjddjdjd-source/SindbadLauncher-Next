package com.sindbad.launcher.next

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.sindbad.launcher.next.ui.SindbadApp
import com.sindbad.launcher.next.ui.theme.SindbadTheme

class MainActivity : ComponentActivity() {

    // Asked once, at first open, before there is anything to launch. A launch runs in a
    // foreground service and its notification is invisible without this on Android 13+;
    // the first launch of a fresh install is exactly when that matters most. A refusal
    // is not fatal: the launch runs either way, it just has nothing to show for it.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        askForNotificationsOnce()
        setContent {
            SindbadTheme {
                SindbadApp()
            }
        }
    }

    private fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
