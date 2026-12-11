package com.shubham.pockettouchguard

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "PocketTouchGuard"
            textSize = 24f
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 24)
        }

        val toggleBtn = Button(this).apply {
            text = "Start / Stop Pocket Guard"
            setOnClickListener {
                if (PocketGuardService.isRunning) {
                    stopService(Intent(this@MainActivity, PocketGuardService::class.java))
                } else {
                    val intent = Intent(this@MainActivity, PocketGuardService::class.java)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        startForegroundService(intent)
                    } else {
                        startService(intent)
                    }
                }
                root.postDelayed({ refreshStatus() }, 350)
            }
        }

        val overlayBtn = Button(this).apply {
            text = "Grant Overlay Permission"
            setOnClickListener {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        val accessibilityBtn = Button(this).apply {
            text = "Enable Accessibility Screen Lock"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val batteryBtn = Button(this).apply {
            text = "Disable Battery Optimization (HyperOS)"
            setOnClickListener {
                try {
                    val intent = Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        }

        root.addView(title)
        root.addView(statusText)
        root.addView(toggleBtn)
        root.addView(overlayBtn)
        root.addView(accessibilityBtn)
        root.addView(batteryBtn)

        setContentView(root)
        requestAppPermissions()
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun requestAppPermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_PHONE_STATE)
        }
        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), 101)
        }
    }

    private fun refreshStatus() {
        val overlayGranted = Settings.canDrawOverlays(this)
        val serviceState = if (PocketGuardService.isRunning) "RUNNING" else "STOPPED"
        val accessibilityState = if (PocketAccessibilityService.isEnabled()) "ENABLED" else "DISABLED"
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryUnrestricted = if (powerManager.isIgnoringBatteryOptimizations(packageName)) "UNRESTRICTED" else "OPTIMIZED"

        statusText.text = buildString {
            appendLine("Service: $serviceState")
            appendLine("Overlay Permission: ${if (overlayGranted) "GRANTED" else "MISSING"}")
            appendLine("Accessibility Lock: $accessibilityState")
            append("Battery Mode: $batteryUnrestricted")
        }
    }
}
