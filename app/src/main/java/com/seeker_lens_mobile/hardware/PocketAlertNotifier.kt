package com.seeker_lens_mobile.hardware

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.seeker_lens_mobile.MainActivity
import com.seeker_lens_mobile.data.PocketWatchRule
import org.json.JSONArray
import org.json.JSONObject

object PocketAlertNotifier {
    const val CHANNEL_ID = "seeker_pocket_alerts"
    private const val PREFS_NAME = "seeker_lens_watch_prefs"
    private const val KEY_RULES_JSON = "armed_watch_rules"
    const val EXTRA_SCAN_MINT = "extra_scan_mint"

    fun ensureNotificationChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Seeker Lens Price & Liquidity Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Real-time Solana long-tail token price & DEX liquidity drop alerts (Powered by CoinGecko API)"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun firePocketNotification(
        context: Context,
        title: String,
        body: String,
        mintToOpen: String,
        notificationId: Int = (System.currentTimeMillis() and 0x7FFFFFFF).toInt(),
    ): Boolean {
        ensureNotificationChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SCAN_MINT, mintToOpen)
        }
        val pending = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val fullBody = "$body\nData Powered by CoinGecko API"
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(fullBody))
            .setSubText("Powered by CoinGecko API")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
        pulseHaptic(context, isDanger = title.contains("Liquidity", ignoreCase = true) || title.contains("Risk", ignoreCase = true))
        return true
    }

    fun pulseHaptic(context: Context, isDanger: Boolean) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                val effect = if (isDanger) {
                    VibrationEffect.createWaveform(longArrayOf(0, 90, 60, 140), -1)
                } else {
                    VibrationEffect.createOneShot(45, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            }
        }
    }

    fun loadWatchRules(context: Context): List<PocketWatchRule> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RULES_JSON, null)
        if (raw.isNullOrBlank()) {
            val defaults = listOf(
                PocketWatchRule(
                    ruleId = "bonk-default",
                    symbol = "BONK",
                    mint = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
                    priceAboveUsd = "0.00000100",
                    priceBelowUsd = null,
                    minReserveUsd = "500000",
                ),
                PocketWatchRule(
                    ruleId = "jup-default",
                    symbol = "JUP",
                    mint = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
                    priceAboveUsd = "0.10",
                    priceBelowUsd = null,
                    minReserveUsd = "250000",
                ),
            )
            saveWatchRules(context, defaults)
            return defaults
        }
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        PocketWatchRule(
                            ruleId = o.optString("ruleId"),
                            symbol = o.optString("symbol", "TOKEN"),
                            mint = o.optString("mint"),
                            priceAboveUsd = o.optString("priceAboveUsd").takeIf { it.isNotBlank() },
                            priceBelowUsd = o.optString("priceBelowUsd").takeIf { it.isNotBlank() },
                            minReserveUsd = o.optString("minReserveUsd").takeIf { it.isNotBlank() },
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveWatchRules(context: Context, rules: List<PocketWatchRule>) {
        val arr = JSONArray()
        for (r in rules) {
            arr.put(
                JSONObject()
                    .put("ruleId", r.ruleId)
                    .put("symbol", r.symbol)
                    .put("mint", r.mint)
                    .put("priceAboveUsd", r.priceAboveUsd ?: "")
                    .put("priceBelowUsd", r.priceBelowUsd ?: "")
                    .put("minReserveUsd", r.minReserveUsd ?: "")
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RULES_JSON, arr.toString())
            .apply()
    }
}
