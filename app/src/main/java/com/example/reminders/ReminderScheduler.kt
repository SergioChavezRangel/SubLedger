package com.example.reminders

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.model.DateHelpers
import com.example.data.model.Subscription
import com.example.data.model.SubscriptionStatus
import java.util.concurrent.TimeUnit

class ReminderScheduler(context: Context) {
    private val appContext = context.applicationContext
    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

    fun syncReminders(subscriptions: List<Subscription>) {
        SubscriptionReminderWorker.ensureChannel(appContext)
        subscriptions.forEach { sub ->
            if (sub.id.isBlank()) return@forEach
            if (sub.reminderEnabled && sub.parsedStatus() == SubscriptionStatus.ACTIVE) {
                scheduleForSubscription(sub)
            } else {
                cancelForSubscription(sub.id)
            }
        }
    }

    fun scheduleForSubscription(subscription: Subscription) {
        if (subscription.id.isBlank()) return
        if (!subscription.reminderEnabled || subscription.parsedStatus() != SubscriptionStatus.ACTIVE) {
            cancelForSubscription(subscription.id)
            return
        }

        val triggerMillis = DateHelpers.reminderTriggerLocalMillis(
            targetUtcMillis = subscription.targetDateEpochMillis,
            reminderDaysBefore = subscription.reminderDaysBefore
        )
        val now = System.currentTimeMillis()
        val delayMillis = triggerMillis - now

        // Skip scheduling past reminders whose target date is already more than a day behind
        if (delayMillis < 0L && subscription.daysUntilTarget(now) < 0) {
            cancelForSubscription(subscription.id)
            return
        }

        val effectiveDelay = delayMillis.coerceAtLeast(TimeUnit.MINUTES.toMillis(1))

        val inputData = Data.Builder()
            .putString(SubscriptionReminderWorker.KEY_SUBSCRIPTION_ID, subscription.id)
            .putString(SubscriptionReminderWorker.KEY_NAME, subscription.name)
            .putString(SubscriptionReminderWorker.KEY_APP_NAME, subscription.appName)
            .putString(
                SubscriptionReminderWorker.KEY_DATE_TYPE_LABEL,
                subscription.parsedDateType().badgeLabel
            )
            .putString(
                SubscriptionReminderWorker.KEY_FORMATTED_DATE,
                subscription.formattedTargetDate()
            )
            .putString(
                SubscriptionReminderWorker.KEY_FORMATTED_PRICE,
                subscription.formattedPrice()
            )
            .build()

        val request = OneTimeWorkRequestBuilder<SubscriptionReminderWorker>()
            .setInitialDelay(effectiveDelay, TimeUnit.MILLISECONDS)
            .setInputData(inputData)
            .addTag(WORK_TAG_ALL)
            .build()

        workManager.enqueueUniqueWork(
            uniqueWorkName(subscription.id),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelForSubscription(subscriptionId: String) {
        if (subscriptionId.isBlank()) return
        workManager.cancelUniqueWork(uniqueWorkName(subscriptionId))
    }

    fun cancelAllReminders() {
        workManager.cancelAllWorkByTag(WORK_TAG_ALL)
    }

    fun sendTestNotificationNow(subscription: Subscription): Boolean {
        return SubscriptionReminderWorker.postNotification(
            context = appContext,
            subscriptionId = subscription.id.ifBlank { subscription.name },
            name = subscription.name,
            appName = subscription.appName,
            dateTypeLabel = subscription.parsedDateType().badgeLabel,
            formattedDate = subscription.formattedTargetDate(),
            formattedPrice = subscription.formattedPrice()
        )
    }

    private fun uniqueWorkName(subscriptionId: String) = "sub_reminder_$subscriptionId"

    companion object {
        private const val WORK_TAG_ALL = "subledger_reminders"

        fun openWebsite(context: Context, rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return false
            val normalized = if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
            return try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }

        fun openCalendarEvent(context: Context, subscription: Subscription): Boolean {
            return try {
                val triggerStart = DateHelpers.reminderTriggerLocalMillis(
                    targetUtcMillis = subscription.targetDateEpochMillis,
                    reminderDaysBefore = 0L,
                    hourOfDay = 9
                )
                val descriptionParts = buildList {
                    add("${subscription.parsedDateType().label}: ${subscription.formattedTargetDate()}")
                    if (subscription.price > 0.0) {
                        add("Cost: ${subscription.formattedPrice()} ${subscription.parsedBillingCycle().label}")
                    }
                    if (subscription.appName.isNotBlank()) add("App: ${subscription.appName}")
                    if (subscription.websiteUrl.isNotBlank()) add("Website: ${subscription.normalizedWebsiteUrl()}")
                    if (subscription.notes.isNotBlank()) add(subscription.notes)
                }
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    putExtra(
                        CalendarContract.Events.TITLE,
                        "${subscription.name} (${subscription.parsedDateType().badgeLabel})"
                    )
                    putExtra(CalendarContract.Events.DESCRIPTION, descriptionParts.joinToString("\n"))
                    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, triggerStart)
                    putExtra(
                        CalendarContract.EXTRA_EVENT_END_TIME,
                        triggerStart + TimeUnit.HOURS.toMillis(1)
                    )
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
