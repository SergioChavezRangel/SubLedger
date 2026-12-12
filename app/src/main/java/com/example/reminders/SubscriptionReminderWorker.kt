package com.example.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R

class SubscriptionReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val subscriptionId = inputData.getString(KEY_SUBSCRIPTION_ID) ?: return Result.success()
        val name = inputData.getString(KEY_NAME) ?: return Result.success()
        val appName = inputData.getString(KEY_APP_NAME).orEmpty()
        val dateTypeLabel = inputData.getString(KEY_DATE_TYPE_LABEL) ?: "Renews"
        val formattedDate = inputData.getString(KEY_FORMATTED_DATE) ?: ""
        val formattedPrice = inputData.getString(KEY_FORMATTED_PRICE) ?: ""

        postNotification(
            context = applicationContext,
            subscriptionId = subscriptionId,
            name = name,
            appName = appName,
            dateTypeLabel = dateTypeLabel,
            formattedDate = formattedDate,
            formattedPrice = formattedPrice
        )
        return Result.success()
    }

    companion object {
        const val CHANNEL_ID = "subscription_reminders"
        const val KEY_SUBSCRIPTION_ID = "subscription_id"
        const val KEY_NAME = "name"
        const val KEY_APP_NAME = "app_name"
        const val KEY_DATE_TYPE_LABEL = "date_type_label"
        const val KEY_FORMATTED_DATE = "formatted_date"
        const val KEY_FORMATTED_PRICE = "formatted_price"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                val existing = manager.getNotificationChannel(CHANNEL_ID)
                if (existing == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.notification_channel_name),
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply {
                        description = context.getString(R.string.notification_channel_desc)
                    }
                    manager.createNotificationChannel(channel)
                }
            }
        }

        fun hasNotificationPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun postNotification(
            context: Context,
            subscriptionId: String,
            name: String,
            appName: String,
            dateTypeLabel: String,
            formattedDate: String,
            formattedPrice: String
        ): Boolean {
            if (!hasNotificationPermission(context)) return false
            ensureChannel(context)

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                subscriptionId.hashCode(),
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val subtitleParts = buildList {
                add("$dateTypeLabel $formattedDate")
                if (formattedPrice.isNotBlank() && formattedPrice != "Free") add(formattedPrice)
                if (appName.isNotBlank() && !appName.equals(name, ignoreCase = true)) {
                    add("App: $appName")
                }
            }

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("$name reminder")
                .setContentText(subtitleParts.joinToString(" • "))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            return try {
                NotificationManagerCompat.from(context).notify(
                    subscriptionId.hashCode(),
                    notification
                )
                true
            } catch (_: SecurityException) {
                false
            }
        }
    }
}
