package com.pranesh.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.openwakeword.OpenWakeWord

class WakeWordService : Service() {
    private var detector: OpenWakeWord? = null
    private val notificationManager by lazy {
        getSystemService(NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListening()
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = listeningNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (detector == null) {
            try {
                detector = OpenWakeWord.Builder(this)
                    .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                    .setThreshold(0.55f)
                    .setDebounceMs(2500L)
                    .build()
                detector?.start {
                    Log.i(TAG, "Hey JARVIS detected")
                    onWakeWordDetected()
                }
            } catch (error: Exception) {
                Log.e(TAG, "Could not start wake-word detector", error)
                notificationManager.notify(NOTIFICATION_ID, statusNotification("Wake-word engine failed. Open JARVIS to retry."))
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun onWakeWordDetected() {
        stopListening()
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationManager.notify(ALERT_NOTIFICATION_ID, wakeDetectedNotification())
        stopSelf()
    }

    private fun stopListening() {
        try {
            detector?.stop()
            detector?.release()
        } catch (error: Exception) {
            Log.w(TAG, "Error while stopping detector", error)
        } finally {
            detector = null
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Always-Ready",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when JARVIS is listening for its wake phrase."
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)

            val alertChannel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "JARVIS Wake Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when JARVIS hears Hey JARVIS."
            }
            notificationManager.createNotificationChannel(alertChannel)
        }
    }

    private fun openJarvisPendingIntent(): PendingIntent {
        val open = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_WAKE_DETECTED, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            101,
            open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun stopPendingIntent(): PendingIntent {
        val stop = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(
            this,
            102,
            stop,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun listeningNotification(): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS is ready")
            .setContentText("Listening locally for “Hey JARVIS”")
            .setContentIntent(openJarvisPendingIntent())
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop listening", stopPendingIntent())
            .build()

    private fun statusNotification(message: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("JARVIS")
            .setContentText(message)
            .setAutoCancel(true)
            .setContentIntent(openJarvisPendingIntent())
            .build()

    private fun wakeDetectedNotification(): Notification =
        Notification.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS heard you")
            .setContentText("Tap to give JARVIS your voice command.")
            .setContentIntent(openJarvisPendingIntent())
            .setAutoCancel(true)
            .build()

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.pranesh.jarvis.action.STOP_WAKE_LISTENING"
        private const val TAG = "JARVIS_WAKE"
        private const val CHANNEL_ID = "jarvis_always_ready"
        private const val ALERT_CHANNEL_ID = "jarvis_wake_alerts"
        private const val NOTIFICATION_ID = 7001
        private const val ALERT_NOTIFICATION_ID = 7002
    }
}
