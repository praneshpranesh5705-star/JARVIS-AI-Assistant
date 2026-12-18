package com.pranesh.jarvis

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private lateinit var transcript: LinearLayout
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var tts: TextToSpeech
    private var ttsReady = false
    private var speakReplies = true
    private val executor = Executors.newSingleThreadExecutor()
    private val history = mutableListOf<Pair<String, String>>()
    private var pendingContactCall: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(3, 12, 25)
        window.navigationBarColor = Color.rgb(3, 12, 25)
        tts = TextToSpeech(this, this)
        buildScreen()
        addMessage("assistant", "JARVIS Android is ready. Enable Always-Ready to listen locally for Hey JARVIS.")
        handleWakeIntent(intent)
        handleVoiceCommandIntent(intent)
        // Start the wake-word listener automatically when JARVIS opens.
        enableAlwaysReady()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.rgb(2, 10, 20))
        }
        val title = TextView(this).apply {
            text = "J A R V I S"
            textSize = 25f
            letterSpacing = 0.28f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(123, 235, 255))
            setPadding(8, 8, 8, 0)
            typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
        }
        val subtitle = TextView(this).apply {
            text = "PERSONAL AI ASSISTANT"
            textSize = 13f
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(102, 203, 235))
            setPadding(8, 0, 8, 4)
        }
        status = TextView(this).apply {
            text = "● SYSTEM ONLINE"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(103, 231, 194))
            setPadding(8, 8, 8, 4)
        }
        val hud = JarvisHudView(this).apply {
            setOnClickListener { startListening() }
            contentDescription = "JARVIS animated voice interface. Tap to speak."
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
        }
        transcript = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(3, 4, 3, 4)
        }
        scroll.addView(transcript)
        input = EditText(this).apply {
            hint = "Talk to JARVIS..."
            textSize = 15f
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(130, 165, 184))
            setPadding(12, 8, 12, 8)
            setBackgroundColor(Color.rgb(10, 31, 49))
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val mic = Button(this).apply {
            text = "🎙"
            setOnClickListener { startListening() }
            setTextColor(Color.rgb(133, 239, 255))
            setBackgroundColor(Color.rgb(12, 48, 69))
        }
        val photo = Button(this).apply {
            text = "＋"
            contentDescription = "Add photo"
            setOnClickListener { chooseImage() }
            setTextColor(Color.rgb(133, 239, 255))
            setBackgroundColor(Color.rgb(12, 48, 69))
        }
        val send = Button(this).apply {
            text = "SEND"
            setOnClickListener { submitText(input.text.toString()) }
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(13, 75, 102))
        }
        val toggle = Button(this).apply {
            text = "VOICE ON"
            setOnClickListener {
                speakReplies = !speakReplies
                text = if (speakReplies) "VOICE ON" else "VOICE OFF"
                if (!speakReplies && ttsReady) tts.stop()
            }
            setTextColor(Color.rgb(145, 239, 255))
            setBackgroundColor(Color.rgb(7, 38, 57))
        }
        val alwaysReady = Button(this).apply {
            text = "ENABLE ALWAYS-READY"
            setOnClickListener { enableAlwaysReady() }
            setTextColor(Color.rgb(145, 239, 255))
            setBackgroundColor(Color.rgb(7, 38, 57))
        }
        controls.addView(mic, LinearLayout.LayoutParams(0, dp(48), 0.72f))
        controls.addView(photo, LinearLayout.LayoutParams(0, dp(48), 0.65f))
        controls.addView(input, LinearLayout.LayoutParams(0, dp(48), 3.0f).apply { setMargins(dp(5), 0, dp(5), 0) })
        controls.addView(send, LinearLayout.LayoutParams(0, dp(48), 0.9f))
        root.addView(title)
        root.addView(subtitle)
        root.addView(status)
        root.addView(hud, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(scroll, LinearLayout.LayoutParams(-1, dp(92)))
        root.addView(controls)
        root.addView(toggle, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(5) })
        root.addView(alwaysReady, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(3) })
        setContentView(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onInit(result: Int) {
        ttsReady = result == TextToSpeech.SUCCESS
        if (ttsReady) {
            tts.language = Locale("en", "IN")
            tts.setSpeechRate(0.96f)
        }
    }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 41)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to JARVIS")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try { startActivityForResult(intent, 42) }
        catch (_: ActivityNotFoundException) { reply("Speech recognition is not available. You can type commands instead.") }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startListening()
        else if (requestCode == 41) reply("Microphone permission was not granted.")
        if (requestCode == 43) { val name = pendingContactCall; pendingContactCall = null; if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && !name.isNullOrBlank()) dialContact(name) else reply("Contacts permission was not granted.") }
        if (requestCode == 44) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) requestNotificationPermissionThenStart()
            else reply("Microphone permission is required for Always-Ready mode.")
        }
        // Notification permission affects notification visibility, not microphone access.
        // Start the foreground listener even if notification permission is declined.
        if (requestCode == 45) startWakeWordService()
    }

    @Deprecated("Uses activity result for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 46 && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) analyzeImage(uri)
            else reply("I could not open that image. Please choose it again.")
        }
        if (requestCode == 42 && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) submitText(spoken)
        }
    }

    private fun enableAlwaysReady() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 44)
            return
        }
        requestNotificationPermissionThenStart()
    }

    private fun requestNotificationPermissionThenStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 45)
        } else {
            startWakeWordService()
        }
    }

    private fun startWakeWordService() {
        try {
            val serviceIntent = Intent(this, WakeWordService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
            else startService(serviceIntent)
            reply("Always-Ready mode started. JARVIS is listening locally for Hey JARVIS. Use the notification to stop listening.")
        } catch (error: Exception) {
            reply("I could not start Always-Ready mode: " + (error.message ?: "permission or system restriction"))
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
        handleVoiceCommandIntent(intent)
    }

    private fun handleVoiceCommandIntent(intent: Intent?) {
        val command = intent?.getStringExtra(EXTRA_VOICE_COMMAND)
        if (!command.isNullOrBlank()) {
            intent.removeExtra(EXTRA_VOICE_COMMAND)
            submitText(command)
        }
    }

    private fun handleWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_WAKE_DETECTED, false) == true) {
            intent.removeExtra(EXTRA_WAKE_DETECTED)
            status.text = "● JARVIS HEARD YOU"
            startListening()
        }
    }

    private fun chooseImage() {
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        try { startActivityForResult(picker, 46) }
        catch (_: Exception) { reply("The image picker is not available on this phone.") }
    }

    private fun analyzeImage(uri: Uri) {
        status.text = "● PREPARING IMAGE"
        executor.execute {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    ?: throw Exception("Could not read the selected image.")
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw Exception("This image format could not be read.")

                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    ?: throw Exception("Could not decode the selected image.")
                val scale = minOf(1f, 1280f / maxOf(bitmap.width, bitmap.height))
                val resized = if (scale < 1f) Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true) else bitmap
                if (resized !== bitmap) bitmap.recycle()

                val output = ByteArrayOutputStream()
                var quality = 78
                resized.compress(Bitmap.CompressFormat.JPEG, quality, output)
                while (output.size() > 850 * 1024 && quality > 42) {
                    output.reset()
                    quality -= 8
                    resized.compress(Bitmap.CompressFormat.JPEG, quality, output)
                }
                resized.recycle()
                if (output.size() > 900 * 1024) throw Exception("The image is too large. Please select a smaller photo.")
                val encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                runOnUiThread {
                    val prompt = input.text.toString().trim().ifBlank { "Please analyze this image and describe what you can see." }
                    input.setText("")
                    addMessage("user", "📷 Image attached\n" + prompt)
                    askGemini(prompt, encoded)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    status.text = "● READY"
                    reply("I could not prepare that image: " + (error.message ?: "unknown error"))
                }
            }
        }
    }

    private fun submitText(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        input.setText("")
        addMessage("user", text)
        if (handlePhoneCommand(text)) return
        askGemini(text)
    }

    private fun handlePhoneCommand(text: String): Boolean {
        // Strip common wake words and filler so natural phrases like
        // "Hey JARVIS, open the YouTube" are handled locally, without Gemini.
        val q = text.lowercase(Locale.ROOT)
            .replace(Regex("\\b(hey|hi|hello)\\s+jarvis\\b"), " ")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\b(the|please|for me|can you|could you)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val app = when {
            Regex("\\b(open|launch|start|run|go to)\\s+(whatsapp|whats app)\\b").containsMatchIn(q) -> "com.whatsapp"
            Regex("\\b(open|launch|start|run|go to)\\s+(youtube|you tube)\\b").containsMatchIn(q) -> "com.google.android.youtube"
            Regex("\\b(open|launch|start|run|go to)\\s+(instagram|insta)\\b").containsMatchIn(q) -> "com.instagram.android"
            Regex("\\b(open|launch|start|run|go to)\\s+(facebook|fb)\\b").containsMatchIn(q) -> "com.facebook.katana"
            Regex("\\b(open|launch|start|run|go to)\\s+(telegram)\\b").containsMatchIn(q) -> "org.telegram.messenger"
            Regex("\\b(open|launch|start|run|go to)\\s+(spotify)\\b").containsMatchIn(q) -> "com.spotify.music"
            Regex("\\b(open|launch|start|run|go to)\\s+(gmail|email)\\b").containsMatchIn(q) -> "com.google.android.gm"
            Regex("\\b(open|launch|start|run|go to)\\s+(chrome|browser)\\b").containsMatchIn(q) -> "com.android.chrome"
            Regex("\\b(open|launch|start|run|go to)\\s+(google maps|maps)\\b").containsMatchIn(q) -> "com.google.android.apps.maps"
            Regex("\\b(open|launch|start|run|go to)\\s+(messages|sms)\\b").containsMatchIn(q) -> "com.google.android.apps.messaging"
            else -> null
        }
        if ((q.startsWith("play ") || q.startsWith("search youtube for ")) &&
            (q.contains("song") || q.contains("music") || q.contains("youtube"))) {
            val searchTerms = q.removePrefix("play ").removePrefix("search youtube for ")
                .replace(Regex("\\s+on youtube$"), "").trim()
            if (searchTerms.isNotBlank()) {
                val url = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(searchTerms))
                launchSafe(Intent(Intent.ACTION_VIEW, url), "Searching YouTube for " + searchTerms + ". Choose a result to play.")
                return true
            }
        }
        if (app != null) {
            val launch = packageManager.getLaunchIntentForPackage(app)
            if (launch != null) {
                startActivity(launch)
                reply("Opening " + appLabel(app) + ".")
            } else reply("That app is not installed or Android did not allow it to be found.")
            return true
        }
        if (q.contains("open camera") || q == "camera") {
            launchSafe(Intent("android.media.action.IMAGE_CAPTURE"), "Opening Camera.")
            return true
        }
        if (q.contains("open settings") || q == "settings") {
            launchSafe(Intent(android.provider.Settings.ACTION_SETTINGS), "Opening Settings.")
            return true
        }
        if (q.contains("open wifi settings") || q.contains("open wi-fi settings")) {
            launchSafe(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS), "Opening Wi-Fi settings.")
            return true
        }
        if (q.startsWith("call ")) {
            val target = q.removePrefix("call ").trim().removePrefix("to ").removePrefix("my ").trim()
            val digits = target.filter { it.isDigit() || it == '+' }
            if (digits.length >= 5) launchSafe(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + digits)), "Review the number and tap Call to place the call.")
            else if (target.isNotBlank()) {
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) dialContact(target)
                else { pendingContactCall = target; requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 43) }
            } else reply("Say a contact name or phone number, for example: call Mom.")
            return true
        }
        if (q.contains("open dialer") || q == "phone") {
            launchSafe(Intent(Intent.ACTION_DIAL), "Opening the phone dialer.")
            return true
        }
        return false
    }

    private fun dialContact(name: String) {
        try {
            val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
            val cursor = contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null, null)
            var number: String? = null
            cursor?.use { cur ->
                val nameCol = cur.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberCol = cur.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cur.moveToNext()) {
                    val savedName = cur.getString(nameCol) ?: continue
                    if (savedName.contains(name, ignoreCase = true)) { number = cur.getString(numberCol); break }
                }
            }
            if (!number.isNullOrBlank()) launchSafe(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))), "I found " + name + ". Review the number and tap Call.")
            else reply("I could not find " + name + " in your contacts.")
        } catch (_: SecurityException) { reply("Contacts permission is required to find that person.") }
    }

    private fun launchSafe(intent: Intent, success: String) {
        try {
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
                reply(success)
            } else reply("No compatible app was found for that command.")
        } catch (_: Exception) { reply("Android could not open that screen.") }
    }

    private fun appLabel(pkg: String): String = when (pkg) {
        "com.whatsapp" -> "WhatsApp"
        "com.google.android.youtube" -> "YouTube"
        "com.android.chrome" -> "Chrome"
        "com.google.android.apps.maps" -> "Google Maps"
        else -> "Messages"
    }

    private fun askGemini(text: String, imageBase64: String? = null) {
        status.text = "● THINKING"
        executor.execute {
            try {
                val body = JSONObject()
                    .put("messages", JSONArray().apply {
                        history.takeLast(12).forEach { (role, value) ->
                            put(JSONObject().put("role", role).put("text", value))
                        }
                        put(JSONObject().put("role", "user").put("text", text))
                    })
                    .put("language", "auto")
                if (!imageBase64.isNullOrBlank()) {
                    body.put("image", JSONObject().put("mimeType", "image/jpeg").put("data", imageBase64))
                }
                val connection = (URL("https://jarvis-ai-assistant-one-zeta.vercel.app/api/chat").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val result = (if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream)
                    .bufferedReader().use { it.readText() }
                connection.disconnect()
                val json = JSONObject(result)
                if (json.has("error")) throw Exception(json.optString("error"))
                val answer = json.optString("reply", "I did not receive a response.")
                runOnUiThread {
                    history.add("user" to text)
                    history.add("assistant" to answer)
                    reply(answer)
                    status.text = "● READY"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    reply("I couldn't reach the AI service: " + (e.message ?: "network error") + ". Please try again.")
                    status.text = "● CONNECTION ISSUE"
                }
            }
        }
    }

    private fun addMessage(role: String, text: String) {
        val bubble = TextView(this).apply {
            this.text = (if (role == "user") "YOU\n" else "JARVIS\n") + text
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(18, 14, 18, 14)
            setBackgroundColor(if (role == "user") Color.rgb(18, 73, 105) else Color.rgb(15, 43, 67))
        }
        transcript.addView(bubble, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 6, 0, 6) })
    }

    private fun reply(text: String) {
        addMessage("assistant", text)
        if (speakReplies && ttsReady) {
            val replyLocale = when {
                Regex("[\\u0B80-\\u0BFF]").containsMatchIn(text) -> Locale("ta", "IN")
                Regex("[\\u0900-\\u097F]").containsMatchIn(text) -> Locale("hi", "IN")
                else -> Locale("en", "IN")
            }
            val languageResult = tts.setLanguage(replyLocale)
            if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale("en", "IN"))
            }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
        }
    }

    override fun onDestroy() {
        if (::tts.isInitialized) { tts.stop(); tts.shutdown() }
        executor.shutdownNow()
        super.onDestroy()
    }
    companion object {
        const val EXTRA_WAKE_DETECTED = "com.pranesh.jarvis.extra.WAKE_DETECTED"
        const val EXTRA_VOICE_COMMAND = "com.pranesh.jarvis.extra.VOICE_COMMAND"
    }

    private class JarvisHudView(context: android.content.Context) : View(context) {
        private val cyan = Color.rgb(105, 235, 255)
        private val blue = Color.rgb(35, 145, 220)
        private val pale = Color.rgb(190, 250, 255)
        private val yellow = Color.rgb(255, 207, 54)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var rotation = 0f
        private val bounds = RectF()

        init {
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            isClickable = true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(width, height) * 0.43f
            if (radius <= 0f) return

            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.2f
            paint.color = cyan
            paint.setShadowLayer(13f, 0f, 0f, cyan)
            canvas.drawCircle(cx, cy, radius, paint)
            paint.clearShadowLayer()

            paint.strokeWidth = radius * 0.105f
            paint.color = blue
            bounds.set(cx - radius * 0.78f, cy - radius * 0.78f, cx + radius * 0.78f, cy + radius * 0.78f)
            canvas.drawArc(bounds, 205f, 248f, false, paint)

            paint.strokeWidth = radius * 0.018f
            paint.color = pale
            bounds.set(cx - radius * 0.64f, cy - radius * 0.64f, cx + radius * 0.64f, cy + radius * 0.64f)
            canvas.drawArc(bounds, rotation * 0.7f, 105f, false, paint)
            canvas.drawArc(bounds, rotation * -0.45f + 180f, 78f, false, paint)

            paint.strokeWidth = 1.5f
            paint.color = cyan
            for (i in 0 until 72) {
                val angle = Math.toRadians((i * 5.0) - 90.0)
                val outer = radius * 0.91f
                val inner = if (i % 3 == 0) radius * 0.82f else radius * 0.865f
                val x1 = cx + kotlin.math.cos(angle).toFloat() * inner
                val y1 = cy + kotlin.math.sin(angle).toFloat() * inner
                val x2 = cx + kotlin.math.cos(angle).toFloat() * outer
                val y2 = cy + kotlin.math.sin(angle).toFloat() * outer
                canvas.drawLine(x1, y1, x2, y2, paint)
            }

            paint.style = Paint.Style.FILL
            for (i in 0 until 6) {
                val angle = Math.toRadians((rotation * 0.55f + i * 13f - 118f).toDouble())
                val x = cx + kotlin.math.cos(angle).toFloat() * radius * 0.68f
                val y = cy + kotlin.math.sin(angle).toFloat() * radius * 0.68f
                paint.color = if (i % 2 == 0) yellow else cyan
                canvas.drawCircle(x, y, radius * 0.014f, paint)
            }

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.1f
            paint.color = Color.argb(90, 105, 220, 255)
            bounds.set(cx - radius * 0.48f, cy - radius * 0.48f, cx + radius * 0.48f, cy + radius * 0.48f)
            canvas.drawCircle(cx, cy, radius * 0.48f, paint)
            bounds.set(cx - radius * 0.34f, cy - radius * 0.34f, cx + radius * 0.34f, cy + radius * 0.34f)
            canvas.drawCircle(cx, cy, radius * 0.34f, paint)

            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            paint.textSize = radius * 0.17f
            paint.color = Color.WHITE
            paint.setShadowLayer(10f, 0f, 0f, cyan)
            canvas.drawText("J.A.R.V.I.S.", cx, cy + radius * 0.055f, paint)
            paint.clearShadowLayer()
            paint.typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
            paint.textSize = radius * 0.045f
            paint.color = cyan
            canvas.drawText("PERSONAL AI SYSTEM", cx, cy + radius * 0.17f, paint)

            rotation = (rotation + 1.15f) % 360f
            postInvalidateDelayed(32)
        }
    }

}
