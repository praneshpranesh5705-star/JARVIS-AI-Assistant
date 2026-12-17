package com.pranesh.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.net.Uri
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.openwakeword.OpenWakeWord
import java.util.Locale

/**
 * Foreground microphone service:
 * 1) listens locally for "Hey JARVIS";
 * 2) automatically starts one speech-recognition turn;
 * 3) handles common local phone commands;
 * 4) returns to wake-word listening.
 *
 * Android may block launching another Activity while the device is locked.
 */
class WakeWordService : Service(), TextToSpeech.OnInitListener {
    private var detector: OpenWakeWord? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var listeningForCommand = false
    private var stopping = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val notificationManager by lazy { getSystemService(NOTIFICATION_SERVICE) as NotificationManager }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            tts?.language = Locale("en", "IN")
            tts?.setSpeechRate(0.96f)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopping = true
            stopListening()
            stopSelf()
            return START_NOT_STICKY
        }
        stopping = false
        startForegroundCompat()
        startWakeWordListening()
        return START_STICKY
    }

    private fun startForegroundCompat() {
        val notification = listeningNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else startForeground(NOTIFICATION_ID, notification)
    }

    private fun startWakeWordListening() {
        if (stopping || detector != null || listeningForCommand) return
        try {
            updateNotification("Checking microphone access…")
            if (!checkMicrophoneCapture()) {
                updateNotification("Microphone test failed. Check microphone access and close other recording apps.")
                Log.e(TAG, "Microphone preflight failed; wake-word engine was not started")
                return
            }

            val newDetector = OpenWakeWord.Builder(this)
                .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                // A slightly more sensitive threshold helps detect normal-volume speech.
                .setThreshold(0.40f)
                .setDebounceMs(2500L)
                .build()
            detector = newDetector
            updateNotification("Wake-word engine started. Say Hey JARVIS.")
            Log.i(TAG, "Wake-word detector constructed; starting on-device audio pipeline")
            newDetector.start { score ->
                if (!listeningForCommand && !stopping) {
                    Log.i(TAG, "Hey JARVIS detected; confidence=$score")
                    updateNotification("JARVIS heard you — listening for your command")
                    beginCommandCapture()
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Could not start wake-word detector", error)
            stopDetectorOnly()
            updateNotification("Wake-word engine failed: ${error.javaClass.simpleName}. Open JARVIS to retry.")
        }
    }

    /**
     * Briefly verifies that Android can open and read the microphone before
     * handing capture to the wake-word library. This probe is released before
     * OpenWakeWord creates its own AudioRecord.
     */
    private fun checkMicrophoneCapture(): Boolean {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return false

        val minBuffer = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) {
            Log.e(TAG, "AudioRecord returned invalid minimum buffer size: $minBuffer")
            return false
        }

        var recorder: AudioRecord? = null
        return try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, 4096)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord did not initialize")
                false
            } else {
                recorder.startRecording()
                val sample = ShortArray(1280)
                val count = recorder.read(sample, 0, sample.size)
                Log.i(TAG, "Microphone preflight read $count samples")
                count > 0
            }
        } catch (error: Exception) {
            Log.e(TAG, "Microphone preflight failed", error)
            false
        } finally {
            try { recorder?.stop() } catch (_: Exception) {}
            try { recorder?.release() } catch (_: Exception) {}
        }
    }

    private fun beginCommandCapture() {
        if (listeningForCommand || stopping) return
        listeningForCommand = true
        stopDetectorOnly()
        updateNotification("JARVIS heard you — listening for your command")
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            speak("Speech recognition is unavailable. Please check Google speech services.")
            returnToWakeWord()
            return
        }
        try {
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { updateNotification("Listening for your command…") }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { updateNotification("Processing your command…") }
                    override fun onError(error: Int) {
                        Log.w(TAG, "Speech recognition error: $error")
                        speak(if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) "I didn't catch that. Say Hey JARVIS to try again." else "I couldn't hear your command. Please try again.")
                        returnToWakeWord()
                    }
                    override fun onResults(results: Bundle?) {
                        val command = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (command.isBlank()) speak("I didn't catch that.")
                        else handleVoiceCommand(command)
                        returnToWakeWord()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            speechRecognizer?.startListening(request)
        } catch (error: Exception) {
            Log.e(TAG, "Could not start speech recognition", error)
            speak("I couldn't start voice recognition.")
            returnToWakeWord()
        }
    }

    private fun handleVoiceCommand(raw: String) {
        val q = raw.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\b(hey|hi|hello)\\s+jarvis\\b"), " ")
            .replace(Regex("\\b(the|please|for me)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim()
        val apps = listOf(
            Triple("whatsapp", "com.whatsapp", "WhatsApp"),
            Triple("you tube", "com.google.android.youtube", "YouTube"),
            Triple("youtube", "com.google.android.youtube", "YouTube"),
            Triple("instagram", "com.instagram.android", "Instagram"),
            Triple("insta", "com.instagram.android", "Instagram"),
            Triple("facebook", "com.facebook.katana", "Facebook"),
            Triple("telegram", "org.telegram.messenger", "Telegram"),
            Triple("spotify", "com.spotify.music", "Spotify"),
            Triple("gmail", "com.google.android.gm", "Gmail"),
            Triple("chrome", "com.android.chrome", "Chrome"),
            Triple("google maps", "com.google.android.apps.maps", "Google Maps"),
            Triple("maps", "com.google.android.apps.maps", "Google Maps"),
            Triple("messages", "com.google.android.apps.messaging", "Messages")
        )
        val target = apps.firstOrNull { (name, _, _) ->
            Regex("\\b(open|launch|start|go to)\\s+$name\\b").containsMatchIn(q)
        }
        if (target != null) {
            val launch = packageManager.getLaunchIntentForPackage(target.second)
            if (launch != null) {
                try {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launch)
                    speak("Opening ${target.third}.")
                } catch (e: Exception) {
                    Log.w(TAG, "Android blocked app launch while backgrounded", e)
                    notifyCommandNeedsUnlock(raw)
                    speak("Please unlock your phone to open ${target.third}.")
                }
            } else speak("${target.third} is not installed.")
            return
        }
        if (q.startsWith("play ") || q.startsWith("search youtube for ")) {
            val terms = q.removePrefix("play ").removePrefix("search youtube for ").trim()
            if (terms.isNotBlank()) {
                try {
                    val url = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(terms))
                    startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    speak("Searching YouTube for $terms.")
                } catch (e: Exception) {
                    notifyCommandNeedsUnlock(raw)
                    speak("Unlock your phone to continue.")
                }
                return
            }
        }
        when {
            q.contains("open camera") || q == "camera" -> openSystemScreen(Intent("android.media.action.IMAGE_CAPTURE"), "Opening Camera.")
            q.contains("open settings") || q == "settings" -> openSystemScreen(Intent(android.provider.Settings.ACTION_SETTINGS), "Opening Settings.")
            q.contains("open wifi") -> openSystemScreen(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS), "Opening Wi-Fi settings.")
            else -> {
                notifyCommandNeedsUnlock(raw)
                speak("I heard $raw. Unlock your phone and tap the JARVIS notification so I can answer.")
            }
        }
    }

    private fun openSystemScreen(intent: Intent, message: String) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            speak(message)
        } catch (e: Exception) {
            speak("Please unlock your phone to continue.")
        }
    }

    private fun notifyCommandNeedsUnlock(command: String) {
        val open = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_VOICE_COMMAND, command)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(this, 103, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS heard your command")
            .setContentText(command)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(ALERT_NOTIFICATION_ID, note)
    }

    private fun speak(message: String) {
        if (ttsReady) tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "jarvis_voice_reply")
    }

    private fun returnToWakeWord() {
        mainHandler.postDelayed({
            if (stopping) return@postDelayed
            try { speechRecognizer?.cancel(); speechRecognizer?.destroy() } catch (_: Exception) {}
            speechRecognizer = null
            listeningForCommand = false
            startWakeWordListening()
        }, 1200L)
    }

    private fun stopDetectorOnly() {
        try { detector?.stop(); detector?.release() } catch (e: Exception) { Log.w(TAG, "Detector stop error", e) }
        detector = null
    }

    private fun stopListening() {
        stopping = true
        stopDetectorOnly()
        try { speechRecognizer?.cancel(); speechRecognizer?.destroy() } catch (_: Exception) {}
        speechRecognizer = null
        listeningForCommand = false
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "JARVIS Always-Ready", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows when JARVIS is listening for its wake phrase."
                setShowBadge(false)
            })
            notificationManager.createNotificationChannel(NotificationChannel(ALERT_CHANNEL_ID, "JARVIS Voice Alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Shows commands that need phone unlock or user attention."
            })
        }
    }

    private fun openJarvisPendingIntent(): PendingIntent {
        val open = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(this, 101, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun stopPendingIntent(): PendingIntent {
        val stop = Intent(this, WakeWordService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(this, 102, stop, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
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

    private fun updateNotification(message: String) {
        notificationManager.notify(NOTIFICATION_ID, listeningNotification().let {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("JARVIS is ready")
                .setContentText(message)
                .setContentIntent(openJarvisPendingIntent())
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Stop listening", stopPendingIntent())
                .build()
        })
    }

    override fun onDestroy() {
        stopListening()
        try { tts?.stop(); tts?.shutdown() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.pranesh.jarvis.action.STOP_WAKE_LISTENING"
        private const val TAG = "JARVIS_WAKE"
        private const val CHANNEL_ID = "jarvis_always_ready"
        private const val ALERT_CHANNEL_ID = "jarvis_voice_alerts"
        private const val NOTIFICATION_ID = 7001
        private const val ALERT_NOTIFICATION_ID = 7002
    }
}
