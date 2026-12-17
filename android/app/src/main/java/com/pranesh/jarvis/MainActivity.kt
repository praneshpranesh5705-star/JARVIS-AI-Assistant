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
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 30, 22, 18)
            setBackgroundColor(Color.rgb(3, 12, 25))
        }
        val title = TextView(this).apply {
            text = "J A R V I S\nPERSONAL ANDROID ASSISTANT"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(116, 225, 255))
            setPadding(8, 12, 8, 20)
        }
        status = TextView(this).apply {
            text = "● READY"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(116, 225, 190))
            setPadding(8, 8, 8, 14)
        }
        val scroll = ScrollView(this)
        transcript = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 8, 4, 8)
        }
        scroll.addView(transcript)
        input = EditText(this).apply {
            hint = "Talk to JARVIS..."
            textSize = 16f
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.rgb(13, 34, 54))
        }
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val mic = Button(this).apply { text = "🎙"; setOnClickListener { startListening() } }
        val photo = Button(this).apply { text = "PHOTO"; setOnClickListener { chooseImage() } }
        val send = Button(this).apply { text = "SEND"; setOnClickListener { submitText(input.text.toString()) } }
        val toggle = Button(this).apply {
            text = "VOICE ON"
            setOnClickListener {
                speakReplies = !speakReplies
                text = if (speakReplies) "VOICE ON" else "VOICE OFF"
                if (!speakReplies && ttsReady) tts.stop()
            }
        }
        val alwaysReady = Button(this).apply {
            text = "ENABLE ALWAYS-READY"
            setOnClickListener { enableAlwaysReady() }
        }
        controls.addView(mic, LinearLayout.LayoutParams(0, -2, 0.8f))
        controls.addView(photo, LinearLayout.LayoutParams(0, -2, 0.9f))
        controls.addView(input, LinearLayout.LayoutParams(0, -2, 3f))
        controls.addView(send, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(title)
        root.addView(status)
        // Keep the main Always-Ready control near the top so it remains visible
        // on smaller phones without needing to scroll to the bottom.
        root.addView(alwaysReady)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(controls)
        root.addView(toggle)
        setContentView(root)
    }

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

}
