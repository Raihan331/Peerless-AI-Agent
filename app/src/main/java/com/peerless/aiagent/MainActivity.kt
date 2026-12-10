package com.peerless.aiagent

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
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
        val btnScheduleAgent = findViewById<Button>(R.id.btnScheduleAgent)
        tvLogs = findViewById(R.id.tvLogs)

        val prefs = getSharedPreferences("AgentPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("gemini_api_key", ""))
        tvLogs.text = prefs.getString("agent_logs", "কোনো টাস্ক এখনো রান হয়নি...")

        requestPermissionsIfNeeded()

        btnSaveKey.setOnClickListener {
            val key = etApiKey.text.toString().trim()
            prefs.edit().putString("gemini_api_key", key).apply()
            Toast.makeText(this, "API Key সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
        }

        btnScheduleAgent.setOnClickListener {
            val apiKey = prefs.getString("gemini_api_key", "") ?: ""
            val prompt = etTaskPrompt.text.toString().trim()
            val delayStr = etDelayMinutes.text.toString().trim()

            if (apiKey.isEmpty()) {
                Toast.makeText(this, "আগে Gemini API Key সেভ করুন", Toast.LENGTH_SHORT).show()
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

            val workRequest = OneTimeWorkRequestBuilder<AgentWorker>()
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .setInputData(inputData)
                .build()

            WorkManager.getInstance(this).enqueue(workRequest)

            val logMsg = "Scheduled ($delayMinutes min): $prompt\n" + tvLogs.text
            prefs.edit().putString("agent_logs", logMsg).apply()
            tvLogs.text = logMsg

            etTaskPrompt.text.clear()
            Toast.makeText(this, "AI Agent টাস্ক শিডিউল করেছে!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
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
