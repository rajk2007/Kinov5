package com.lagradost.cloudstream3.services

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntentCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.rajk2007.kino.debug.KinoLifecycleLog
import com.lagradost.cloudstream3.api.TMDBApi
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.AppContextUtils.createNotificationChannel
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.concurrent.TimeUnit

const val KINO_ENGAGEMENT_CHANNEL_ID = "kino.engagement"
const val KINO_ENGAGEMENT_WORK_NAME = "work_kino_engagement_one_time"

/**
 * V83: the twice-daily TMDB BUZZ (Raj: "can tmdb send message user 2 times
 * in a day first would be between 11 am to 2 pm and second notification
 * would be between 7 pm to 1 am"). One message per window, picked from
 * TMDB's trending list — "\"Ramayana\" is trending right now", "Everyone
 * is watching \"Dune\"", etc. Two windows:
 *   window 1: 11:00–14:00   (posts at ~11:00)
 *   window 2: 19:00–24:00   (posts at ~19:00 — the sane reading of Raj's
 *                            "7 pm to 1 am": a post after midnight would
 *                            wake the user, so the slot targets 19:00 and
 *                            the whole evening stays covered)
 *
 * Scheduling: a fixed-interval PeriodicWork could straddle a window and
 * miss it for days, so this worker runs as a ONE-TIME work chained to the
 * NEXT window's start every time: enqueue(context) computes the delay to
 * the next window start (11:00 or 19:00, whichever comes next) and books a
 * unique one-time work; when the worker fires inside a window it posts
 * (deduped by date+window so a re-run never double-posts) and then books
 * the following window before exiting. The chain is exact-slot,
 * self-perpetuating, and KEEPs the existing booking if the app relaunches.
 */
class KinoEngagementWorker(context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    companion object {
        private const val MORNING_SLOT = 11   // 11:00
        private const val EVENING_SLOT = 19    // 19:00

        /** Hours of the two window starts, in order. */
        private val SLOTS = listOf(MORNING_SLOT, EVENING_SLOT)

        fun enqueue(context: Context) {
            enqueueWithPolicy(context, ExistingWorkPolicy.KEEP)
        }

        private fun enqueueNext(context: Context) {
            enqueueWithPolicy(context, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

        private fun enqueueWithPolicy(context: Context, policy: ExistingWorkPolicy) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val delayMs = millisUntilNextSlot(System.currentTimeMillis())

            val request = OneTimeWorkRequestBuilder<KinoEngagementWorker>()
                .addTag(KINO_ENGAGEMENT_WORK_NAME)
                .setConstraints(constraints)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()

            // KEEP on app launch avoids moving an existing booking. Worker
            // follow-ups use APPEND_OR_REPLACE so the next slot is queued
            // behind the currently running unique work instead of dropped.
            WorkManager.getInstance(context).enqueueUniqueWork(
                KINO_ENGAGEMENT_WORK_NAME,
                policy,
                request
            )
        }

        /**
         * Millis from `now` to the next window start (today's next slot,
         * or tomorrow's 11:00 once today's evening slot has passed).
         */
        internal fun millisUntilNextSlot(nowMs: Long): Long {
            val now = Calendar.getInstance().apply { timeInMillis = nowMs }
            val today = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            for (slot in SLOTS) {
                val slotTime = (today.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, slot)
                }
                // a slot that is less than an hour old may still be worth
                // booking if the window has not fired today; otherwise skip
                if (slotTime.timeInMillis - nowMs > 0) {
                    return slotTime.timeInMillis - nowMs
                }
            }
            // both slots passed today -> tomorrow 11:00
            val tomorrow = (today.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, MORNING_SLOT)
            }
            return tomorrow.timeInMillis - nowMs
        }
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    override suspend fun doWork(): Result {
        KinoLifecycleLog.log("KinoEngagementWorker.doWork", "entry id=$id attempt=$runAttemptCount")
        Log.i("KinoWorker", "doWork entry id=$id attempt=$runAttemptCount")
        try {
            val now = Calendar.getInstance()
            val hour = now.get(Calendar.HOUR_OF_DAY)
            // firing inside a window means the slot landed at the window
            // START (11 or 19) — a drift of up to ~1h is still the window
            val windowName = when (hour) {
                in 11..13 -> "morning"
                in 19..23 -> "evening"
                else -> {
                    // drifted outside both windows: just book the next one
                    enqueueNext(applicationContext)
                    return Result.success()
                }
            }

            val dateKey = android.text.format.DateFormat.format("yyyy-MM-dd", now).toString()
            val dedupePath = "kino_engagement_last/$windowName"
            val lastPosted = com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey<String>(dedupePath)

            if (lastPosted == dateKey) {
                enqueueNext(applicationContext)
                return Result.success()
            }

            val api = TMDBApi.create()
            val trending = withTimeoutOrNull(20_000L) {
                api.getTrendingAllDay(TMDBApi.API_KEY).results
                    .filterNot { it.title.isNullOrBlank() && it.name.isNullOrBlank() }
                    .take(10)
            }
            if (trending.isNullOrEmpty()) {
                // no network / TMDB down — try again in 30 minutes, still
                // inside the window
                val retry = OneTimeWorkRequestBuilder<KinoEngagementWorker>()
                    .addTag(KINO_ENGAGEMENT_WORK_NAME)
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                    )
                    .setInitialDelay(30, TimeUnit.MINUTES)
                    .build()
                WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                    "${KINO_ENGAGEMENT_WORK_NAME}_retry",
                    ExistingWorkPolicy.REPLACE,
                    retry
                )
                return Result.success()
            }

            val pick = trending.randomOrNull() ?: run {
                enqueueNext(applicationContext)
                return Result.success()
            }

            val title = pick.displayTitle()
            val posterUrl = pick.poster_path?.let { TMDBApi.IMAGE_BASE_URL + it }
            // V84: the copy follows the notification-card reference — a
            // "Watch X" title line and a one-sentence hook (Raj's mockup:
            // "Watch Ramayana — It's now trending on KINO...").
            val (notifTitle, message) = when ((0..1).random()) {
                0 -> "Watch $title" to "It's now trending on KINO. Don't miss this one!"
                else -> "Everyone's Watching $title" to "Join millions and experience it on KINO."
            }

            applicationContext.createNotificationChannel(
                KINO_ENGAGEMENT_CHANNEL_ID,
                "Kino Buzz",
                "Trending and most-watched suggestions from Kino, twice a day"
            )

            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            val pendingIntent = PendingIntentCompat.getActivity(applicationContext, 0, intent, 0, false)

            val notification = NotificationCompat.Builder(applicationContext, KINO_ENGAGEMENT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_cloudstream_monochrome_big)
                .setContentTitle(notifTitle)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setColor(applicationContext.colorFromAttribute(R.attr.colorPrimary))
                .build()

            // record the dedupe BEFORE posting so a crash mid-post cannot
            // double-post the same window
            com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey(dedupePath, dateKey)
            notificationManager.notify(
                (windowName + dateKey).hashCode(),
                notification
            )

            // the same message lands in the in-app center under the bell
            KinoNotificationCenter.add(
                title = notifTitle,
                message = message,
                posterUrl = posterUrl,
                kind = "engagement"
            )

            // book the next window before exiting
            enqueueNext(applicationContext)
            return Result.success()
        } catch (t: Throwable) {
            logError(t)
            // never let the chain die: book the next window anyway
            try {
                enqueueNext(applicationContext)
            } catch (t2: Throwable) {
                logError(t2)
            }
            return Result.success()
        } finally {
            KinoLifecycleLog.log("KinoEngagementWorker.doWork", "exit id=$id attempt=$runAttemptCount")
            Log.i("KinoWorker", "doWork exit id=$id attempt=$runAttemptCount")
        }
    }
}
