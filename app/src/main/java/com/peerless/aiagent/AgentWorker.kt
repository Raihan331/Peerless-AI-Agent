package com.peerless.aiagent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class AgentWorker(appContext: Context, workerParams: WorkerParameters) :
    Worker(appContext, workerParams) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun doWork(): Result {
        val taskPrompt = inputData.getString("TASK_PROMPT") ?: return Result.failure()
        val prefs = applicationContext.getSharedPreferences("AgentPrefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("gemini_api_key", "") ?: ""

        if (apiKey.isEmpty()) {
            logMessage("[ERROR] API Key পাওয়া যায়নি!")
            return Result.failure()
        }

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

        val (aiResponseText, errorMsg) = callGemini(apiKey, "$systemInstruction\n\nUser Task: $taskPrompt")

        if (aiResponseText == null) {
            logMessage("[API ERROR] $errorMsg")
            showNotification("AI Agent Error", errorMsg ?: "Unknown API Error")
            return Result.failure()
        }

        return try {
            val cleanJson = aiResponseText.replace("```json", "").replace("```", "").trim()
            val decision = JSONObject(cleanJson)
            val action = decision.optString("action", "NOTIFY_RESULT")
            val phone = decision.optString("phone_number", "")
            val title = decision.optString("title", "AI Agent Task Done")
            val content = decision.optString("content", aiResponseText)

            if (action == "SEND_SMS" && phone.isNotBlank()) {
                val smsManager = applicationContext.getSystemService(SmsManager::class.java)
                smsManager.sendTextMessage(phone, null, content, null, null)
                logMessage("[DONE - SMS] To $phone: $content")
                showNotification("AI Agent: SMS Sent", "To $phone: $content")
            } else {
                logMessage("[DONE] $title: $content")
                showNotification(title, content)
            }

            Result.success()
        } catch (e: Exception) {
            logMessage("[DONE - RAW] $aiResponseText")
            showNotification("AI Agent Result", aiResponseText)
            Result.success()
        }
    }

    private fun callGemini(apiKey: String, fullPrompt: String): Pair<String?, String?> {
        val url = "[https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey](https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey)"
        val textPart = JSONObject().put("text", fullPrompt)
        val partsArray = JSONArray().put(textPart)
        val contentObj = JSONObject().put("parts", partsArray)
        val payload = JSONObject().put("contents", JSONArray().put(contentObj))

        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(url).post(body).build()

        return try {
            client.newCall(request).execute().use { response ->
                val respStr = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    return Pair(null, "HTTP ${response.code}: $respStr")
                }
                val json = JSONObject(respStr)
                val text = json.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                Pair(text, null)
            }
        } catch (e: Exception) {
            Pair(null, e.message ?: "Network error")
        }
    }

    private fun logMessage(msg: String) {
        val prefs = applicationContext.getSharedPreferences("AgentPrefs", Context.MODE_PRIVATE)
        val oldLogs = prefs.getString("agent_logs", "") ?: ""
        prefs.edit().putString("agent_logs", "$msg\n\n$oldLogs").apply()
    }

    private fun showNotification(title: String, message: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "AI_AGENT_CHANNEL"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "AI Agent Tasks",
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(channel)
        }

        val notif = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        manager.notify(Random.nextInt(1000, 99999), notif)
    }
}
