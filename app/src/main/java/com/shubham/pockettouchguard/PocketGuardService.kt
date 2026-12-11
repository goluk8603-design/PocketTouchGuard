package com.shubham.pockettouchguard

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs

class PocketGuardService : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var proximitySensor: Sensor? = null
    private var lightSensor: Sensor? = null
    private var accelSensor: Sensor? = null

    private lateinit var windowManager: WindowManager
    private lateinit var powerManager: PowerManager
    private var overlayView: View? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val handler = Handler(Looper.getMainLooper())
    private val networkExecutor = Executors.newSingleThreadExecutor()

    private var proximityDist = 5f
    private var proximityMax = 5f
    private var lux = 100f
    private var az = 0f

    private var isInPocket = false
    private var isScreenReceiverRegistered = false

    @Volatile
    private var remoteSettings = RemoteSettings()

    data class RemoteSettings(
        val protectionEnabled: Boolean = true,
        val maintenanceMode: Boolean = false,
        val bannerMessage: String = "",
        val minLuxThreshold: Float = 15.0f,
        val delayMs: Long = 350L
    )

    companion object {
        private const val CHANNEL_ID = "pocket_guard_channel"
        private const val NOTIF_ID = 101
        private const val SETTINGS_URL = "https://pockettouchguard-default-rtdb.firebaseio.com/settings.json"
        var isServiceRunning = false
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    evaluatePocketState()
                    if (isInPocket) {
                        handler.removeCallbacks(lockRunnable)
                        showOverlay()
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    handler.removeCallbacks(lockRunnable)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        proximityMax = proximitySensor?.maximumRange ?: 5f
        proximityDist = proximityMax

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }

        registerSensors()
        registerScreenReceiver()
        fetchRemoteSettings()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun registerScreenReceiver() {
        if (!isScreenReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            registerReceiver(screenReceiver, filter)
            isScreenReceiverRegistered = true
        }
    }

    private fun unregisterScreenReceiver() {
        if (isScreenReceiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (_: Exception) {
            }
            isScreenReceiverRegistered = false
        }
    }

    private fun registerSensors() {
        proximitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        lightSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> proximityDist = event.values[0]
            Sensor.TYPE_LIGHT -> lux = event.values[0]
            Sensor.TYPE_ACCELEROMETER -> az = event.values[2]
        }
        evaluatePocketState()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun isBluetoothCallAudioActive(): Boolean {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null) {
            @Suppress("DEPRECATION")
            if (audioManager.isBluetoothScoOn || audioManager.isBluetoothA2dpOn) {
                return true
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                if (outputs.any {
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
                    }
                ) {
                    return true
                }
            }
        }

        val hasBtPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        if (hasBtPermission) {
            try {
                val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = bluetoothManager?.adapter
                if (adapter != null && adapter.isEnabled) {
                    val headsetState = adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
                    val a2dpState = adapter.getProfileConnectionState(BluetoothProfile.A2DP)
                    if (headsetState == BluetoothProfile.STATE_CONNECTED ||
                        a2dpState == BluetoothProfile.STATE_CONNECTED
                    ) {
                        return true
                    }
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        return false
    }

    private fun evaluatePocketState() {
        val proximityNear = proximitySensor != null && proximityDist < minOf(proximityMax, 5f)
        val darkOrDim = lux <= remoteSettings.minLuxThreshold
        val notFlatOnTable = abs(az) < 8.5f

        val proximityPocket = proximityNear && (darkOrDim || notFlatOnTable)
        val fallbackPocket = (proximitySensor == null || proximityPocket) && (lux <= 5.0f && abs(az) < 8.0f)

        val shouldPauseForCall = CallStateReceiver.isCallActive && !isBluetoothCallAudioActive()
        val inPocketNow = remoteSettings.protectionEnabled && !shouldPauseForCall &&
            (proximityPocket || fallbackPocket)

        if (inPocketNow && !isInPocket) {
            isInPocket = true
            handler.removeCallbacks(lockRunnable)
            handler.postDelayed(lockRunnable, remoteSettings.delayMs)
        } else if (!inPocketNow && isInPocket) {
            isInPocket = false
            handler.removeCallbacks(lockRunnable)
            hideOverlay()
        }
    }

    private val lockRunnable = Runnable {
        if (isInPocket) {
            showOverlay()
        }
    }

    private fun showOverlay() {
        if (overlayView != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_SYSTEM_ERROR
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.CENTER
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        val container = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(235, 10, 10, 15))
            isClickable = true
            isFocusable = false
            setOnTouchListener { _, event ->
                event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE
            }
        }

        val textLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Pocket Mode Active"
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "Touch blocked to prevent accidental presses.\nRemove phone from pocket to unlock."
            setTextColor(Color.LTGRAY)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 0)
        }

        textLayout.addView(title)
        textLayout.addView(subtitle)

        val frameParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        container.addView(textLayout, frameParams)

        try {
            windowManager.addView(container, params)
            overlayView = container
            PocketAccessibilityService.instance?.onOverlayShown()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun hideOverlay() {
        overlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (e: Exception) {
                e.printStackTrace()
            }
            overlayView = null
            PocketAccessibilityService.instance?.onOverlayHidden()
        }
    }

    private fun fetchRemoteSettings() {
        networkExecutor.execute {
            try {
                val url = URL(SETTINGS_URL)
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.requestMethod = "GET"
                if (conn.responseCode == 200) {
                    val text = conn.inputStream.bufferedReader().readText()
                    val json = JSONObject(text)
                    remoteSettings = RemoteSettings(
                        protectionEnabled = json.optBoolean("protection_enabled", true),
                        maintenanceMode = json.optBoolean("maintenance_mode", false),
                        bannerMessage = json.optString("banner_message", ""),
                        minLuxThreshold = json.optDouble("min_lux_threshold", 15.0).toFloat(),
                        delayMs = json.optLong("delay_ms", 350L)
                    )
                }
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pocket Touch Guard Service",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.setShowBadge(false)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PocketTouchGuard Active")
            .setContentText("Monitoring proximity & light sensors")
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        isServiceRunning = false
        handler.removeCallbacks(lockRunnable)
        sensorManager.unregisterListener(this)
        unregisterScreenReceiver()
        hideOverlay()
        networkExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
