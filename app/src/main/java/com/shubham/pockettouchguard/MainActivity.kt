package com.shubham.pockettouchguard

import android.Manifest
import android.app.Activity
import android.content.ComponentName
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
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var toggleBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scrollView = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 64, 48, 64)
        }

        val title = TextView(this).apply {
            text = "Pocket Touch Guard"
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }

        statusText = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, 32)
        }

        toggleBtn = Button(this).apply {
            setOnClickListener {
                if (PocketGuardService.isServiceRunning) {
                    stopService(Intent(this@MainActivity, PocketGuardService::class.java))
                } else {
                    startPocketService()
                }
                window.decorView.postDelayed({ refreshStatus() }, 300)
            }
        }

        val overlayBtn = Button(this).apply {
            text = "1. Grant Overlay Permission"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
            }
        }

        val restrictedBtn = Button(this).apply {
            text = "2. Allow Restricted Settings (App Info)"
            setOnClickListener {
                openAppDetailsSettings()
            }
        }

        val accBtn = Button(this).apply {
            text = "3. Enable Accessibility Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val batteryBtn = Button(this).apply {
            text = "4. Disable Battery Optimization"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val intent = Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
            }
        }

        val autostartBtn = Button(this).apply {
            text = "5. HyperOS: Enable Autostart"
            setOnClickListener {
                openXiaomiAutostartSettings()
            }
        }

        val otherPermsBtn = Button(this).apply {
            text = "6. HyperOS: Other Permissions (Pop-up)"
            setOnClickListener {
                openXiaomiOtherPermissions()
            }
        }

        val permBtn = Button(this).apply {
            text = "7. Grant Phone, Bluetooth & Notification Perms"
            setOnClickListener {
                requestRuntimePermissions()
            }
        }

        val hyperOsNote = TextView(this).apply {
            text = "Redmi Note 14 Pro / HyperOS / Android 14-15 Guide:\n" +
                "• For sideloaded APK, tap 'Allow Restricted Settings (App Info)' -> top-right 3 dots -> 'Allow restricted settings' BEFORE enabling Accessibility Service.\n" +
                "• Enable 'Autostart' so protection restarts automatically.\n" +
                "• In 'Other Permissions', enable 'Display pop-up windows while running in background'."
            textSize = 13f
            setPadding(0, 32, 0, 0)
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(toggleBtn)
        layout.addView(overlayBtn)
        layout.addView(restrictedBtn)
        layout.addView(accBtn)
        layout.addView(batteryBtn)
        layout.addView(autostartBtn)
        layout.addView(otherPermsBtn)
        layout.addView(permBtn)
        layout.addView(hyperOsNote)

        scrollView.addView(layout)
        setContentView(scrollView)
        requestRuntimePermissions()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun startPocketService() {
        val intent = Intent(this, PocketGuardService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun openAppDetailsSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun openXiaomiAutostartSettings() {
        try {
            val intent = Intent().apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            }
            startActivity(intent)
        } catch (_: Exception) {
            openAppDetailsSettings()
        }
    }

    private fun openXiaomiOtherPermissions() {
        try {
            val intent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                putExtra("extra_pkgname", packageName)
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                val fallbackIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                    putExtra("extra_pkgname", packageName)
                }
                startActivity(fallbackIntent)
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }
    }

    private fun requestRuntimePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val needed = mutableListOf<String>()
            if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_PHONE_STATE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (needed.isNotEmpty()) {
                requestPermissions(needed.toTypedArray(), 1001)
            }
        }
    }

    private fun refreshStatus() {
        val overlayOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else true

        val accOk = isAccessibilityEnabled()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm.isIgnoringBatteryOptimizations(packageName)
        } else true

        val btPermOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else true

        val running = PocketGuardService.isServiceRunning

        statusText.text = """
            Service Running: ${if (running) "YES" else "NO"}
            Overlay Permission: ${if (overlayOk) "GRANTED" else "MISSING"}
            Accessibility Service: ${if (accOk) "ENABLED" else "DISABLED"}
            Battery Unoptimized: ${if (batteryOk) "YES" else "NO"}
            Bluetooth Connect Perm: ${if (btPermOk) "GRANTED" else "MISSING"}
        """.trimIndent()

        toggleBtn.text = if (running) "Stop Pocket Guard" else "Start Pocket Guard"
    }

    private fun isAccessibilityEnabled(): Boolean {
        val pref = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return pref.contains(packageName)
    }
}
