package com.peerless.aiagent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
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

        if (apiKey.isEmpty()) return Result.failure()

        val systemInstruction = """
            You are an all-in-one autonomous Android AI Agent capable of controlling the user's phone.
            Map the request to: SEND_SMS, MAKE_CALL, OPEN_WHATSAPP, SET_ALARM, SET_TIMER, OPEN_APP, WEB_SEARCH, TOGGLE_TORCH, OPEN_SETTINGS, or NOTIFY_RESULT.
            Return ONLY valid JSON:
            {"action": "ACTION_NAME", "target": "string", "content": "string", "title": "string", "num1": 0, "num2": 0}
        """.trimIndent()

        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey"
        val textPart = JSONObject().put("text", "$systemInstruction\n\nUser Task: $taskPrompt")
        val payload = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("parts", JSONArray().put(textPart)))
        )

        val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(url).post(body).build()

        return try {
            client.newCall(request).execute().use { response ->
                val respStr = response.body?.string() ?: return Result.failure()
                if (!response.isSuccessful) return Result.failure()

                val json = JSONObject(respStr)
                val aiResponseText = json.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")

                val cleanJson = aiResponseText.replace("```json", "").replace("```", "").trim()
                val decision = JSONObject(cleanJson)

                Handler(Looper.getMainLooper()).post {
                    val resultSummary = DeviceActionExecutor.execute(applicationContext, decision)
                    val oldLogs = prefs.getString("agent_logs", "") ?: ""
                    prefs.edit().putString("agent_logs", "[DONE] $resultSummary\n\n$oldLogs").apply()
                    showNotification("AI Agent Executed", resultSummary)
                }
                Result.success()
            }
        } catch (e: Exception) {
            Result.failure()
        }
    }

    private fun showNotification(title: String, message: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "AI_AGENT_CHANNEL"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "AI Agent Tasks", NotificationManager.IMPORTANCE_HIGH)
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
