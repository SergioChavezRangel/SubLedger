package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Currency
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

enum class DateType(val label: String, val badgeLabel: String) {
    RENEWAL("Renewal Date", "Renews"),
    EXPIRATION("Expiration Date", "Expires");

    companion object {
        fun fromRaw(raw: String): DateType =
            entries.firstOrNull { it.name == raw } ?: RENEWAL
    }
}

enum class BillingCycle(val label: String, val shortLabel: String) {
    WEEKLY("Weekly", "/wk"),
    MONTHLY("Monthly", "/mo"),
    QUARTERLY("Quarterly", "/qtr"),
    YEARLY("Yearly", "/yr"),
    ONE_TIME("One-time", "");

    companion object {
        fun fromRaw(raw: String): BillingCycle =
            entries.firstOrNull { it.name == raw } ?: MONTHLY
    }
}

enum class SubscriptionCategory(val label: String) {
    STREAMING("Streaming"),
    SOFTWARE("Software"),
    CLOUD("Cloud"),
    FITNESS("Fitness"),
    GAMING("Gaming"),
    NEWS("News"),
    UTILITIES("Utilities"),
    OTHER("Other");

    companion object {
        fun fromRaw(raw: String): SubscriptionCategory =
            entries.firstOrNull { it.name == raw } ?: OTHER
    }
}

enum class SubscriptionStatus(val label: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    CANCELLED("Cancelled");

    companion object {
        fun fromRaw(raw: String): SubscriptionStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class CurrencyOption(val code: String, val symbol: String) {
    USD("USD", "$"),
    EUR("EUR", "€"),
    GBP("GBP", "£"),
    CAD("CAD", "CA$"),
    AUD("AUD", "A$"),
    MXN("MXN", "MX$"),
    JPY("JPY", "¥"),
    INR("INR", "₹"),
    BRL("BRL", "R$");

    companion object {
        fun fromRaw(raw: String): CurrencyOption =
            entries.firstOrNull { it.code == raw } ?: USD
    }
}

@Keep
@IgnoreExtraProperties
data class Subscription(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val appName: String = "",
    val websiteUrl: String = "",
    val dateType: String = DateType.RENEWAL.name,
    val targetDateEpochMillis: Long = 0L,
    val billingCycle: String = BillingCycle.MONTHLY.name,
    val price: Double = 0.0,
    val currency: String = CurrencyOption.USD.code,
    val category: String = SubscriptionCategory.OTHER.name,
    val reminderEnabled: Boolean = true,
    val reminderDaysBefore: Long = 3L,
    val notes: String = "",
    val status: String = SubscriptionStatus.ACTIVE.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun parsedDateType(): DateType = DateType.fromRaw(dateType)
    fun parsedBillingCycle(): BillingCycle = BillingCycle.fromRaw(billingCycle)
    fun parsedCategory(): SubscriptionCategory = SubscriptionCategory.fromRaw(category)
    fun parsedStatus(): SubscriptionStatus = SubscriptionStatus.fromRaw(status)
    fun parsedCurrency(): CurrencyOption = CurrencyOption.fromRaw(currency)

    fun monthlyEquivalentPrice(): Double {
        if (parsedStatus() != SubscriptionStatus.ACTIVE) return 0.0
        return when (parsedBillingCycle()) {
            BillingCycle.WEEKLY -> price * 52.0 / 12.0
            BillingCycle.MONTHLY -> price
            BillingCycle.QUARTERLY -> price / 3.0
            BillingCycle.YEARLY -> price / 12.0
            BillingCycle.ONE_TIME -> 0.0
        }
    }

    fun formattedPrice(): String {
        if (price <= 0.0) return "Free"
        return try {
            val fmt = NumberFormat.getCurrencyInstance(Locale.US)
            fmt.currency = Currency.getInstance(parsedCurrency().code)
            fmt.format(price)
        } catch (_: Exception) {
            "${parsedCurrency().symbol}${String.format(Locale.US, "%.2f", price)}"
        }
    }

    fun formattedTargetDate(): String = DateHelpers.formatUtcDay(targetDateEpochMillis)

    fun daysUntilTarget(nowMillis: Long = System.currentTimeMillis()): Int =
        DateHelpers.daysUntilUtcDay(targetDateEpochMillis, nowMillis)

    fun countdownLabel(nowMillis: Long = System.currentTimeMillis()): String {
        val days = daysUntilTarget(nowMillis)
        return when {
            days < -1 -> "${-days}d overdue"
            days == -1 -> "1d overdue"
            days == 0 -> "Due today"
            days == 1 -> "Tomorrow"
            days <= 30 -> "In ${days}d"
            else -> {
                val months = days / 30
                if (months == 1) "In 1 mo" else "In $months mos"
            }
        }
    }

    fun normalizedWebsiteUrl(): String {
        val trimmed = websiteUrl.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun displayHost(): String {
        val trimmed = websiteUrl.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore("/")
    }
}

object DateHelpers {
    private const val MILLIS_PER_DAY = 86_400_000L

    fun todayUtcStartMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        val local = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(
                local.get(Calendar.YEAR),
                local.get(Calendar.MONTH),
                local.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0
            )
            set(Calendar.MILLISECOND, 0)
        }
        return utc.timeInMillis
    }

    fun daysFromTodayUtcMillis(daysOffset: Int, nowMillis: Long = System.currentTimeMillis()): Long {
        val base = todayUtcStartMillis(nowMillis)
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = base
            add(Calendar.DAY_OF_MONTH, daysOffset)
        }
        return utc.timeInMillis
    }

    fun daysUntilUtcDay(targetUtcMillis: Long, nowMillis: Long = System.currentTimeMillis()): Int {
        val todayUtc = todayUtcStartMillis(nowMillis)
        val diff = targetUtcMillis - todayUtc
        return if (diff >= 0L) {
            (diff / MILLIS_PER_DAY).toInt()
        } else {
            -ceil((-diff).toDouble() / MILLIS_PER_DAY.toDouble()).toInt()
        }
    }

    fun formatUtcDay(utcMillis: Long): String {
        val sdf = SimpleDateFormat("MMM d, yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(utcMillis))
    }

    fun advanceByCycle(utcMillis: Long, cycle: BillingCycle): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcMillis
        }
        when (cycle) {
            BillingCycle.WEEKLY -> utc.add(Calendar.WEEK_OF_YEAR, 1)
            BillingCycle.MONTHLY -> utc.add(Calendar.MONTH, 1)
            BillingCycle.QUARTERLY -> utc.add(Calendar.MONTH, 3)
            BillingCycle.YEARLY -> utc.add(Calendar.YEAR, 1)
            BillingCycle.ONE_TIME -> utc.add(Calendar.MONTH, 1)
        }
        return utc.timeInMillis
    }

    fun reminderTriggerLocalMillis(
        targetUtcMillis: Long,
        reminderDaysBefore: Long,
        hourOfDay: Int = 9
    ): Long {
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = targetUtcMillis
        }
        val local = Calendar.getInstance().apply {
            clear()
            set(
                utc.get(Calendar.YEAR),
                utc.get(Calendar.MONTH),
                utc.get(Calendar.DAY_OF_MONTH),
                hourOfDay,
                0,
                0
            )
            add(Calendar.DAY_OF_MONTH, -reminderDaysBefore.toInt())
        }
        return local.timeInMillis
    }
}
