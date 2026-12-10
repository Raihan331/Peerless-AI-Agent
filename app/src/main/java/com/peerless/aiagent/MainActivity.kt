package com.peerless.aiagent

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.telephony.SmsManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var tvLogs: TextView
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val etApiKey = findViewById<EditText>(R.id.etApiKey)
        val btnSaveKey = findViewById<Button>(R.id.btnSaveKey)
        val etTaskPrompt = findViewById<EditText>(R.id.etTaskPrompt)
        val etDelayMinutes = findViewById<EditText>(R.id.etDelayMinutes)
        val cbRepeat = findViewById<CheckBox>(R.id.cbRepeat)
        val btnScheduleAgent = findViewById<Button>(R.id.btnScheduleAgent)
        val btnStopAll = findViewById<Button>(R.id.btnStopAll)
        val btnRefreshLogs = findViewById<Button>(R.id.btnRefreshLogs)
        tvLogs = findViewById(R.id.tvLogs)

        val prefs = getSharedPreferences("AgentPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("gemini_api_key", ""))
        refreshLogView()

        requestPermissionsIfNeeded()

        btnSaveKey.setOnClickListener {
            val key = etApiKey.text.toString().trim()
            prefs.edit().putString("gemini_api_key", key).apply()
            Toast.makeText(this, "API Key সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
        }

        btnRefreshLogs.setOnClickListener {
            refreshLogView()
            Toast.makeText(this, "Logs আপডেট হয়েছে", Toast.LENGTH_SHORT).show()
        }

        btnStopAll.setOnClickListener {
            WorkManager.getInstance(this).cancelAllWork()
            appendLog("[STOPPED] সব শিডিউল করা টাস্ক বাতিল করা হয়েছে।")
            Toast.makeText(this, "সব টাস্ক বন্ধ করা হয়েছে", Toast.LENGTH_SHORT).show()
        }

        btnScheduleAgent.setOnClickListener {
            val typedKey = etApiKey.text.toString().trim()
            if (typedKey.isNotEmpty()) {
                prefs.edit().putString("gemini_api_key", typedKey).apply()
            }

            val apiKey = prefs.getString("gemini_api_key", "") ?: ""
            val prompt = etTaskPrompt.text.toString().trim()
            val delayStr = etDelayMinutes.text.toString().trim()

            if (apiKey.isEmpty()) {
                Toast.makeText(this, "আগে Gemini API Key দিন", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (prompt.isEmpty()) {
                Toast.makeText(this, "টাস্ক লিখুন", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val delayMinutes = delayStr.toLongOrNull() ?: 0L

            // যদি 0 মিনিট দেওয়া হয়, তবে সরাসরি এখনই রান করবে (WorkManager-এর অপেক্ষা ছাড়া)
            if (delayMinutes == 0L) {
                appendLog("[RUNNING NOW...] $prompt")
                runTaskDirectly(apiKey, prompt)
            } else {
                val inputData = Data.Builder()
                    .putString("TASK_PROMPT", prompt)
                    .build()

                val oneTimeWork = OneTimeWorkRequestBuilder<AgentWorker>()
                    .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                    .setInputData(inputData)
                    .build()

                WorkManager.getInstance(this).enqueue(oneTimeWork)
                appendLog("[SCHEDULED - ${delayMinutes}m] $prompt")
            }

            // যদি রিপিট চেকবক্সে টিক দেওয়া থাকে, তবে প্রতি ১৫ মিনিট পরপর চলতে থাকবে
            if (cbRepeat.isChecked) {
                val inputData = Data.Builder()
                    .putString("TASK_PROMPT", prompt)
                    .build()

                val periodicWork = PeriodicWorkRequestBuilder<AgentWorker>(15, TimeUnit.MINUTES)
                    .setInitialDelay(15, TimeUnit.MINUTES)
                    .setInputData(inputData)
                    .build()

                WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                    "PeerlessPeriodicAgent",
                    ExistingPeriodicWorkPolicy.UPDATE,
                    periodicWork
                )
                appendLog("[REPEAT ENABLED - 15m] $prompt")
            }

            etTaskPrompt.text.clear()
        }
    }

    private fun runTaskDirectly(apiKey: String, taskPrompt: String) {
        thread {
            val systemInstruction = """
                You are an autonomous Android AI Agent. Analyze the user's task and decide the exact action.
                Return ONLY valid JSON without markdown formatting:
                {
                  "action": "SEND_SMS" or "NOTIFY_RESULT",
                  "phone_number": "phone number if action is SEND_SMS, else empty",
                  "title": "Short title for notification",
                  "content": "The actual SMS message text OR the detailed answer/result for the user"
                }
            """.trimIndent()

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey"
            val textPart = JSONObject().put("text", "$systemInstruction\n\nUser Task: $taskPrompt")
            val payload = JSONObject().put(
                "contents",
                JSONArray().put(JSONObject().put("parts", JSONArray().put(textPart)))
            )

            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder().url(url).post(body).build()

            try {
                client.newCall(request).execute().use { response ->
                    val respStr = response.body?.string() ?: ""
                    if (!response.isSuccessful) {
                        val err = "HTTP ${response.code}: $respStr"
                        runOnUiThread {
                            appendLog("[API ERROR] $err")
                            showDirectNotification("AI Agent Error", err)
                        }
                        return@thread
                    }

                    val json = JSONObject(respStr)
                    val aiResponseText = json.getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text")

                    val cleanJson = aiResponseText.replace("```json", "").replace("```", "").trim()
                    val decision = JSONObject(cleanJson)
                    val action = decision.optString("action", "NOTIFY_RESULT")
                    val phone = decision.optString("phone_number", "")
                    val title = decision.optString("title", "AI Agent Task Done")
                    val content = decision.optString("content", aiResponseText)

                    runOnUiThread {
                        if (action == "SEND_SMS" && phone.isNotBlank()) {
                            val smsManager = getSystemService(SmsManager::class.java)
                            smsManager.sendTextMessage(phone, null, content, null, null)
                            appendLog("[DONE - SMS] To $phone: $content")
                            showDirectNotification("AI Agent: SMS Sent", "To $phone: $content")
                        } else {
                            appendLog("[DONE] $title: $content")
                            showDirectNotification(title, content)
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    appendLog("[ERROR] ${e.message}")
                    showDirectNotification("AI Agent Error", e.message ?: "Unknown Error")
                }
            }
        }
    }

    private fun showDirectNotification(title: String, message: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "AI_AGENT_CHANNEL"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "AI Agent Tasks",
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(channel)
        }

        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        manager.notify(Random.nextInt(1000, 99999), notif)
    }

    override fun onResume() {
        super.onResume()
        refreshLogView()
    }

    private fun appendLog(msg: String) {
        val prefs = getSharedPreferences("AgentPrefs", Context.MODE_PRIVATE)
        val oldLogs = prefs.getString("agent_logs", "") ?: ""
        val updated = "$msg\n\n$oldLogs"
        prefs.edit().putString("agent_logs", updated).apply()
        tvLogs.text = updated
    }

    private fun refreshLogView() {
        val prefs = getSharedPreferences("AgentPrefs", Context.MODE_PRIVATE)
        tvLogs.text = prefs.getString("agent_logs", "কোনো টাস্ক এখনো রান হয়নি...")
    }

    private fun requestPermissionsIfNeeded() {
        val perms = mutableListOf(Manifest.permission.SEND_SMS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 202)
        }
    }
}
