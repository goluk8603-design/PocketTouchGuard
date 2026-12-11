package com.shubham.pockettouchguard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 96, 48, 48)
        }

        val titleText = TextView(this).apply {
            text = "PocketTouchGuard"
            textSize = 24f
            setPadding(0, 0, 0, 32)
        }

        statusText = TextView(this).apply {
            text = "Loading remote config..."
            textSize = 15f
            setPadding(0, 0, 0, 40)
        }

        val overlayBtn = Button(this).apply {
            text = "Grant Overlay Permission"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
            }
        }

        val startBtn = Button(this).apply {
            text = "Start Pocket Guard"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    statusText.text = "Please grant overlay permission first."
                    return@setOnClickListener
                }
                val serviceIntent = Intent(this@MainActivity, PocketGuardService::class.java)
                ContextCompat.startForegroundService(this@MainActivity, serviceIntent)
                statusText.text = "Pocket Guard Service started."
            }
        }

        val stopBtn = Button(this).apply {
            text = "Stop Pocket Guard"
            setOnClickListener {
                stopService(Intent(this@MainActivity, PocketGuardService::class.java))
                statusText.text = "Pocket Guard Service stopped."
            }
        }

        layout.addView(titleText)
        layout.addView(statusText)
        layout.addView(overlayBtn)
        layout.addView(startBtn)
        layout.addView(stopBtn)
        setContentView(layout)

        requestRuntimePermissions()
        loadRemoteSettings()
    }

    private fun requestRuntimePermissions() {
        val perms = mutableListOf(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 100)
        }
    }

    private fun loadRemoteSettings() {
        RemoteConfigManager.fetchSettings { settings ->
            runOnUiThread {
                statusText.text = buildString {
                    append("Enabled: ${settings.enabled}\n")
                    append("Lock Delay: ${settings.lockDelayMs} ms\n")
                    append("Unlock Taps: ${settings.unlockTapCount}\n")
                    if (settings.noticeMessage.isNotBlank()) {
                        append("Notice: ${settings.noticeMessage}")
                    }
                }
            }
        }
    }
}
