package com.shubham.pockettouchguard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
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
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

class PocketGuardService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var proximitySensor: Sensor? = null
    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null

    private val handler = Handler(Looper.getMainLooper())
    private var remoteSettings = RemoteSettings()
    private var tapCount = 0
    private var isNear = false

    private val lockRunnable = Runnable {
        if (isNear && remoteSettings.enabled && !CallStateReceiver.isCallActive) {
            showOverlay()
        }
    }

    private val configRefreshRunnable = object : Runnable {
        override fun run() {
            RemoteConfigManager.fetchSettings { settings ->
                handler.post {
                    remoteSettings = settings
                    if (!settings.enabled) {
                        removeOverlay()
                    }
                }
            }
            handler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(101, buildNotification())

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        proximitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }

        handler.post(configRefreshRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_PROXIMITY) return
        val maxRange = proximitySensor?.maximumRange ?: 5f
        val nearNow = event.values[0] < maxRange

        if (nearNow && !isNear) {
            isNear = true
            handler.removeCallbacks(lockRunnable)
            if (remoteSettings.enabled && !CallStateReceiver.isCallActive) {
                handler.postDelayed(lockRunnable, remoteSettings.lockDelayMs)
            }
        } else if (!nearNow && isNear) {
            isNear = false
            handler.removeCallbacks(lockRunnable)
            removeOverlay()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun showOverlay() {
        if (overlayView != null || !Settings.canDrawOverlays(this)) return

        tapCount = 0
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(235, 10, 14, 23))
            setPadding(48, 48, 48, 48)
        }

        val titleView = TextView(this).apply {
            text = "Pocket Touch Guard Active"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
        }

        val subtitleView = TextView(this).apply {
            val extra = if (remoteSettings.noticeMessage.isNotBlank()) {
                "\n\n${remoteSettings.noticeMessage}"
            } else {
                ""
            }
            text = "Tap ${remoteSettings.unlockTapCount} times to unlock$extra"
            setTextColor(Color.LTGRAY)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 0)
        }

        container.addView(titleView)
        container.addView(subtitleView)

        container.setOnClickListener {
            tapCount++
            if (tapCount >= remoteSettings.unlockTapCount) {
                removeOverlay()
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        overlayView = container
        windowManager.addView(container, params)
    }

    private fun removeOverlay() {
        overlayView?.let { view ->
            try {
                windowManager.removeView(view)
            } catch (_: Exception) {
            }
            overlayView = null
        }
        tapCount = 0
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "pocket_guard_channel",
                "PocketTouchGuard Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, "pocket_guard_channel")
            .setContentTitle("PocketTouchGuard")
            .setContentText("Pocket protection is active")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        sensorManager.unregisterListener(this)
        removeOverlay()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
