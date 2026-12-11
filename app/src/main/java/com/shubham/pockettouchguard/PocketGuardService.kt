package com.shubham.pockettouchguard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class PocketGuardService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var proximitySensor: Sensor? = null
    private var lightSensor: Sensor? = null
    private var accelSensor: Sensor? = null

    private lateinit var windowManager: WindowManager
    private lateinit var powerManager: PowerManager
    private var overlayView: View? = null

    private val handler = Handler(Looper.getMainLooper())
    private var isInPocket = false
    private var tapCount = 0

    private var proximityNear = false
    private var isDark = false
    private var isPocketOrientation = false

    @Volatile
    private var remoteSettings = RemoteSettings()

    companion object {
        @Volatile
        var isRunning = false
    }

    private val lockRunnable = Runnable {
        if (isInPocket && remoteSettings.enabled && !CallStateReceiver.isCallActive) {
            if (!powerManager.isInteractive) {
                return@Runnable
            }
            if (remoteSettings.turnScreenOffInPocket) {
                val locked = PocketAccessibilityService.lockScreenNow()
                if (locked) {
                    removeOverlay()
                    return@Runnable
                }
            }
            showOverlay()
        }
    }

    private val configRefreshRunnable = object : Runnable {
        override fun run() {
            refreshRemoteConfig()
            handler.postDelayed(this, 15_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                1001,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(1001, buildNotification())
        }

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

        proximitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        lightSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }

        refreshRemoteConfig()
        handler.postDelayed(configRefreshRunnable, 15_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun refreshRemoteConfig() {
        Thread {
            val fetched = RemoteConfigManager.fetchSettings()
            handler.post {
                remoteSettings = fetched
            }
        }.start()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return

        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> {
                val maxRange = proximitySensor?.maximumRange ?: 5f
                proximityNear = event.values[0] < maxRange
            }
            Sensor.TYPE_LIGHT -> {
                val lux = event.values[0]
                isDark = lux <= 5.0f
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val az = event.values[2]
                isPocketOrientation = abs(az) < 8.0f
            }
            else -> return
        }

        evaluatePocketState()
    }

    private fun evaluatePocketState() {
        if (!remoteSettings.enabled || CallStateReceiver.isCallActive) {
            isInPocket = false
            handler.removeCallbacks(lockRunnable)
            removeOverlay()
            return
        }

        val fallbackPocket = (lightSensor != null && accelSensor != null && isDark && isPocketOrientation) ||
            (lightSensor != null && accelSensor == null && isDark)

        val inPocketNow = proximityNear || fallbackPocket

        if (inPocketNow) {
            if (!isInPocket) {
                isInPocket = true
                handler.removeCallbacks(lockRunnable)
                handler.postDelayed(lockRunnable, remoteSettings.lockDelayMs.coerceAtLeast(250L))
            }
        } else {
            isInPocket = false
            handler.removeCallbacks(lockRunnable)
            removeOverlay()
        }
    }

    private fun showOverlay() {
        if (overlayView != null) return
        if (!Settings.canDrawOverlays(this)) return

        tapCount = 0

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#E6000000"))
            setPadding(48, 48, 48, 48)
        }

        val textView = TextView(this).apply {
            text = if (remoteSettings.noticeMessage.isNotBlank()) {
                "Pocket Touch Guard Active\n${remoteSettings.noticeMessage}\nTap ${remoteSettings.unlockTapCount} times to unlock"
            } else {
                "Pocket Touch Guard Active\nTap ${remoteSettings.unlockTapCount} times to unlock"
            }
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
        }

        layout.addView(textView)

        layout.setOnClickListener {
            tapCount++
            val required = remoteSettings.unlockTapCount.coerceAtLeast(1)
            val left = required - tapCount
            if (left <= 0) {
                removeOverlay()
            } else {
                textView.text = if (remoteSettings.noticeMessage.isNotBlank()) {
                    "Pocket Touch Guard Active\n${remoteSettings.noticeMessage}\nTap $left more time(s) to unlock"
                } else {
                    "Pocket Touch Guard Active\nTap $left more time(s) to unlock"
                }
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
            PixelFormat.TRANSLUCENT
        )

        overlayView = layout
        try {
            windowManager.addView(overlayView, params)
        } catch (_: Exception) {
            overlayView = null
        }
    }

    private fun removeOverlay() {
        overlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
            overlayView = null
        }
    }

    private fun buildNotification(): Notification {
        val channelId = "pocket_guard_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Pocket Touch Guard",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("PocketTouchGuard Active")
            .setContentText("Monitoring pocket state")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .build()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        handler.removeCallbacks(lockRunnable)
        handler.removeCallbacks(configRefreshRunnable)
        sensorManager.unregisterListener(this)
        removeOverlay()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
