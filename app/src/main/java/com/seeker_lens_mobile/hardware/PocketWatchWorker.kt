package com.seeker_lens_mobile.hardware

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.seeker_lens_mobile.data.SeekerProxyClient
import java.util.concurrent.TimeUnit

/**
 * Background Android WorkManager Sentinel evaluating armed price & DEX liquidity-floor rules
 * against live CoinGecko Onchain API data while Seeker is in the user's pocket.
 */
class PocketWatchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val rules = PocketAlertNotifier.loadWatchRules(applicationContext)
        if (rules.isEmpty()) return Result.success()

        return try {
            val triggered = SeekerProxyClient.evaluateWatchRules(rules)
            triggered.forEachIndexed { idx, item ->
                val summary = item.reasons.joinToString(" • ")
                PocketAlertNotifier.firePocketNotification(
                    context = applicationContext,
                    title = "Seeker Lens Alert: ${item.symbol} ($${item.livePriceUsd})",
                    body = "$summary | Pool Reserve: $${item.liveReserveUsd}",
                    mintToOpen = item.mint,
                    notificationId = 4100 + idx,
                )
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "seeker_lens_periodic_watch"

        fun schedulePeriodicSentinel(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<PocketWatchWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req,
            )
        }
    }
}
