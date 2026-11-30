package com.edgeflow.gestures.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.edgeflow.gestures.data.ConfigRepository
import com.edgeflow.gestures.service.EdgeAccessibilityService
import com.edgeflow.gestures.ui.theme.EdgeFlowTheme

class MainActivity : ComponentActivity() {

    private lateinit var repository: ConfigRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        repository = ConfigRepository.getInstance(this)

        setContent {
            EdgeFlowTheme {
                val config by repository.config.collectAsState()
                var serviceRunning by remember { mutableStateOf(EdgeAccessibilityService.isRunning()) }
                var canWriteSettings by remember { mutableStateOf(Settings.System.canWrite(this)) }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            serviceRunning = EdgeAccessibilityService.isRunning()
                            canWriteSettings = Settings.System.canWrite(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                MainScreen(
                    config = config,
                    isServiceRunning = serviceRunning,
                    canWriteSettings = canWriteSettings,
                    onOpenAccessibilitySettings = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenWriteSettings = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                        startActivity(intent)
                    },
                    onUpdateConfig = { transform -> repository.updateConfig(transform) },
                    onResetDefaults = { repository.resetToDefaults() }
                )
            }
        }
    }
}
