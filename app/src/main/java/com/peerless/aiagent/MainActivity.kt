package com.peerless.aiagent

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var tvLogs: TextView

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
            // ইউজার যদি Save Key চাপতে ভুলে যান, তবুও বক্স থেকে Key নিয়ে সেভ করবে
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
            val inputData = Data.Builder()
                .putString("TASK_PROMPT", prompt)
                .build()

            if (cbRepeat.isChecked) {
                val periodicWork = PeriodicWorkRequestBuilder<AgentWorker>(15, TimeUnit.MINUTES)
                    .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                    .setInputData(inputData)
                    .build()

                WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                    "PeerlessPeriodicAgent",
                    ExistingPeriodicWorkPolicy.UPDATE,
                    periodicWork
                )
                appendLog("[SCHEDULED - REPEAT 15m] $prompt")
            } else {
                val oneTimeWork = OneTimeWorkRequestBuilder<AgentWorker>()
                    .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                    .setInputData(inputData)
                    .build()

                WorkManager.getInstance(this).enqueue(oneTimeWork)
                appendLog("[SCHEDULED - ${delayMinutes}m] $prompt")
            }

            etTaskPrompt.text.clear()
            Toast.makeText(this, "AI Agent কাজ শুরু করেছে!", Toast.LENGTH_SHORT).show()
        }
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
