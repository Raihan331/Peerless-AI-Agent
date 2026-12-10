package com.peerless.aiagent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.telephony.SmsManager
import org.json.JSONObject
import java.net.URLEncoder

object DeviceActionExecutor {

    fun execute(context: Context, decision: JSONObject): String {
        val action = decision.optString("action", "NOTIFY_RESULT")
        val target = decision.optString("target", "").trim()
        val content = decision.optString("content", "").trim()
        val num1 = decision.optInt("num1", 0)
        val num2 = decision.optInt("num2", 0)

        return try {
            when (action) {
                "SEND_SMS" -> {
                    if (target.isBlank()) return "ফোন নম্বর পাওয়া যায়নি"
                    val smsManager = context.getSystemService(SmsManager::class.java)
                    smsManager.sendTextMessage(target, null, content, null, null)
                    "SMS পাঠানো হয়েছে ($target): $content"
                }

                "MAKE_CALL" -> {
                    if (target.isBlank()) return "ফোন নম্বর পাওয়া যায়নি"
                    val callIntent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$target")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(callIntent)
                    "কল করা হচ্ছে: $target"
                }

                "OPEN_WHATSAPP" -> {
                    val cleanPhone = target.replace("+", "").replace(" ", "").replace("-", "")
                    val formattedPhone = if (cleanPhone.startsWith("01")) "88$cleanPhone" else cleanPhone
                    val encodedText = URLEncoder.encode(content, "UTF-8")
                    val uri = Uri.parse("https://api.whatsapp.com/send?phone=$formattedPhone&text=$encodedText")
                    val waIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(waIntent)
                    "WhatsApp ওপেন করা হয়েছে: $target"
                }

                "SET_ALARM" -> {
                    val alarmIntent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, num1)
                        putExtra(AlarmClock.EXTRA_MINUTES, num2)
                        putExtra(AlarmClock.EXTRA_MESSAGE, content.ifBlank { "AI Agent Alarm" })
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(alarmIntent)
                    String.format("অ্যালার্ম সেট হয়েছে: %02d:%02d (%s)", num1, num2, content)
                }

                "SET_TIMER" -> {
                    val seconds = if (num1 > 0) num1 else 60
                    val timerIntent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                        putExtra(AlarmClock.EXTRA_MESSAGE, content.ifBlank { "AI Timer" })
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(timerIntent)
                    "$seconds সেকেন্ডের টাইমার চালু হয়েছে"
                }

                "OPEN_APP" -> {
                    val launched = launchAppByName(context, target)
                    if (launched) "অ্যাপ ওপেন করা হয়েছে: $target"
                    else "ফোনে '$target' অ্যাপটি খুঁজে পাওয়া যায়নি"
                }

                "WEB_SEARCH" -> {
                    val query = URLEncoder.encode(content.ifBlank { target }, "UTF-8")
                    val url = if (target.lowercase().contains("youtube")) {
                        "https://www.youtube.com/results?search_query=$query"
                    } else {
                        "https://www.google.com/search?q=$query"
                    }
                    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(webIntent)
                    "সার্চ ওপেন করা হয়েছে: ${content.ifBlank { target }}"
                }

                "TOGGLE_TORCH" -> {
                    val turnOn = target.lowercase() == "on" || content.lowercase().contains("on")
                    val camManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                    val cameraId = camManager.cameraIdList[0]
                    camManager.setTorchMode(cameraId, turnOn)
                    if (turnOn) "ফ্ল্যাশলাইট (টর্চ) অন করা হয়েছে" else "ফ্ল্যাশলাইট অফ করা হয়েছে"
                }

                "OPEN_SETTINGS" -> {
                    val settingsAction = when {
                        target.lowercase().contains("wifi") -> Settings.ACTION_WIFI_SETTINGS
                        target.lowercase().contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS
                        target.lowercase().contains("display") -> Settings.ACTION_DISPLAY_SETTINGS
                        target.lowercase().contains("battery") -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                        target.lowercase().contains("location") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                        else -> Settings.ACTION_SETTINGS
                    }
                    val intent = Intent(settingsAction).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    "সেটিংস ওপেন করা হয়েছে: $target"
                }

                else -> {
                    val title = decision.optString("title", "AI Agent")
                    "$title: $content"
                }
            }
        } catch (e: Exception) {
            "কাজটি করতে সমস্যা হয়েছে (${action}): ${e.message}"
        }
    }

    private fun launchAppByName(context: Context, appNameQuery: String): Boolean {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val queryLower = appNameQuery.lowercase()

        for (resolveInfo in apps) {
            val label = resolveInfo.loadLabel(pm).toString().lowercase()
            val pkg = resolveInfo.activityInfo.packageName.lowercase()
            if (label.contains(queryLower) || pkg.contains(queryLower)) {
                val launchIntent = pm.getLaunchIntentForPackage(resolveInfo.activityInfo.packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launchIntent)
                    return true
                }
            }
        }
        return false
    }
}
