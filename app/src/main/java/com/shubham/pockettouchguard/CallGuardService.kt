package com.shubham.pockettouchguard

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class CallGuardService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var touchBlockView: View
    private val windowParams = WindowManager.LayoutParams().apply {
        type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        format = PixelFormat.TRANSLUCENT
        flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_FULLSCREEN or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        width = WindowManager.LayoutParams.MATCH_PARENT
        height = WindowManager.LayoutParams.MATCH_PARENT
        gravity = Gravity.TOP or Gravity.START
    }

    private var callGuardEnabled = false
    private lateinit var phoneStateListener: android.telephony.PhoneStateListener

    companion object {
        const val NOTIFICATION_ID = 1
        const val CHANNEL_ID = "call_guard_channel"
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        showForegroundNotification()
        initializeOverlay()
        registerPhoneStateListener()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Call Guard Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Monitors phone calls and blocks touch input"
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun showForegroundNotification() {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("PocketTouchGuard")
            .setContentText("Monitoring calls... Tap to stop.")
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun initializeOverlay() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        touchBlockView = LayoutInflater.from(this).inflate(
            android.R.layout.simple_list_item_1, null
        ).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setOnTouchListener { _, _ -> true } // Block all touch
        }

        // Create a visible overlay with UNLOCK button
        val overlayView = createOverlayWithUnlockButton()

        windowManager.addView(touchBlockView, windowParams)
    }

    @Suppress("DEPRECATION")
    private fun createOverlayWithUnlockButton(): View {
        val unlockParams = WindowManager.LayoutParams().apply {
            type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_PHONE
            }
            format = PixelFormat.TRANSLUCENT
            flags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            width = WindowManager.LayoutParams.MATCH_PARENT
            height = WindowManager.LayoutParams.MATCH_HEIGHT
            gravity = Gravity.CENTER
        }

        val unlockView = LayoutInflater.from(this).inflate(
            android.R.layout.simple_list_item_1, null
        ).apply {
            setBackgroundColor(Color.BLACK)
            setAlpha(0.9f)
            findViewById&lt;TextView&gt;(android.R.id.text1).apply {
                text = "🔒 CALL IN PROGRESS\n\nTouch blocked\n\nTap to unlock"
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }
            setOnClickListener {
                removeOverlay()
                Toast.makeText(this@CallGuardService, "Touch unlock: Service stopped.", Toast.LENGTH_LONG).show()
                stopSelf()
            }
        }

        windowManager.addView(unlockView, unlockParams)

        return unlockView
    }

    private fun removeOverlay() {
        try {
            windowManager.removeView(touchBlockView)
        } catch (e: Exception) {
            // View already removed
        }
    }

    private fun registerPhoneStateListener() {
        phoneStateListener = object : android.telephony.PhoneStateListener() {
            override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                super.onCallStateChanged(state, phoneNumber)
                when (state) {
                    android.telephony.PhoneStateListener.CALL_STATE_OFFHOOK -> {
                        callGuardEnabled = true
                    }
                    android.telephony.PhoneStateListener.CALL_STATE_IDLE -> {
                        callGuardEnabled = false
                        removeOverlay()
                    }
                }
            }
        }

        val telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as android.telephony.TelephonyManager
        telephonyManager.listen(phoneStateListener, android.telephony.PhoneStateListener.LISTEN_CALL_STATE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        try {
            windowManager.removeView(touchBlockView)
        } catch (e: Exception) {
            // Already removed
        }
        try {
            val telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as android.telephony.TelephonyManager
            telephonyManager.listen(phoneStateListener, android.telephony.PhoneStateListener.LISTEN_NONE)
        } catch (e: Exception) {
            // Already unregistered
        }
    }
}
