package com.example.data

import android.content.Context
import com.example.R
import com.example.data.model.BillingCycle
import com.example.data.model.CurrencyOption
import com.example.data.model.DateHelpers
import com.example.data.model.DateType
import com.example.data.model.Subscription
import com.example.data.model.SubscriptionCategory
import com.example.data.model.SubscriptionStatus
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

data class SubscriptionDraft(
    val name: String,
    val appName: String,
    val websiteUrl: String,
    val dateType: DateType,
    val targetDateEpochMillis: Long,
    val billingCycle: BillingCycle,
    val price: Double,
    val currency: CurrencyOption,
    val category: SubscriptionCategory,
    val reminderEnabled: Boolean,
    val reminderDaysBefore: Long,
    val notes: String,
    val status: SubscriptionStatus
)

class SubscriptionRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) {
            "User must be signed in with Google before accessing Firestore."
        }
        return uid
    }

    private fun userSubscriptionsCollection(uid: String) =
        db.collection("users").document(uid).collection("subscriptions")

    fun observeSubscriptions(userId: String): Flow<List<Subscription>> = flow {
        val signedInUid = requireUserId()
        check(signedInUid == userId) { "Signed-in user mismatch for subscription stream." }
        val path = "users/$userId/subscriptions"
        emitAll(
            userSubscriptionsCollection(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Subscription::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    private fun validateDraft(draft: SubscriptionDraft): SubscriptionDraft {
        val cleanName = draft.name.trim()
        require(cleanName.length in 1..80) { "Subscription name must be 1–80 characters." }
        val cleanAppName = draft.appName.trim().take(80)
        val cleanWebsite = draft.websiteUrl.trim().take(300)
        val cleanNotes = draft.notes.trim().take(500)
        require(draft.targetDateEpochMillis in 0L..MAX_EPOCH_MILLIS) {
            "Please select a valid date."
        }
        require(draft.price in 0.0..1_000_000.0 && !draft.price.isNaN()) {
            "Price must be between 0 and 1,000,000."
        }
        require(draft.reminderDaysBefore in 0L..90L) {
            "Reminder lead time must be between 0 and 90 days."
        }
        return draft.copy(
            name = cleanName,
            appName = cleanAppName,
            websiteUrl = cleanWebsite,
            notes = cleanNotes
        )
    }

    suspend fun addSubscription(userId: String, draft: SubscriptionDraft): Result<String> {
        var docPath = "users/$userId/subscriptions"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            val clean = validateDraft(draft)
            val docRef = userSubscriptionsCollection(uid).document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to clean.name,
                "appName" to clean.appName,
                "websiteUrl" to clean.websiteUrl,
                "dateType" to clean.dateType.name,
                "targetDateEpochMillis" to clean.targetDateEpochMillis,
                "billingCycle" to clean.billingCycle.name,
                "price" to clean.price,
                "currency" to clean.currency.code,
                "category" to clean.category.name,
                "reminderEnabled" to clean.reminderEnabled,
                "reminderDaysBefore" to clean.reminderDaysBefore,
                "notes" to clean.notes,
                "status" to clean.status.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateSubscription(
        userId: String,
        subscriptionId: String,
        draft: SubscriptionDraft
    ): Result<Unit> {
        var docPath = "users/$userId/subscriptions/$subscriptionId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(subscriptionId.isNotBlank()) { "Subscription ID must not be blank." }
            val clean = validateDraft(draft)
            val docRef = userSubscriptionsCollection(uid).document(subscriptionId)
            docPath = docRef.path
            val updates = mapOf(
                "name" to clean.name,
                "appName" to clean.appName,
                "websiteUrl" to clean.websiteUrl,
                "dateType" to clean.dateType.name,
                "targetDateEpochMillis" to clean.targetDateEpochMillis,
                "billingCycle" to clean.billingCycle.name,
                "price" to clean.price,
                "currency" to clean.currency.code,
                "category" to clean.category.name,
                "reminderEnabled" to clean.reminderEnabled,
                "reminderDaysBefore" to clean.reminderDaysBefore,
                "notes" to clean.notes,
                "status" to clean.status.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleReminder(
        userId: String,
        subscriptionId: String,
        enabled: Boolean,
        daysBefore: Long
    ): Result<Unit> {
        var docPath = "users/$userId/subscriptions/$subscriptionId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(subscriptionId.isNotBlank()) { "Subscription ID must not be blank." }
            require(daysBefore in 0L..90L) { "Reminder lead time must be between 0 and 90 days." }
            val docRef = userSubscriptionsCollection(uid).document(subscriptionId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "reminderEnabled" to enabled,
                    "reminderDaysBefore" to daysBefore,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun advanceRenewalDate(
        userId: String,
        subscription: Subscription
    ): Result<Long> {
        var docPath = "users/$userId/subscriptions/${subscription.id}"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(subscription.id.isNotBlank()) { "Subscription ID must not be blank." }
            val nextDate = DateHelpers.advanceByCycle(
                subscription.targetDateEpochMillis,
                subscription.parsedBillingCycle()
            )
            require(nextDate in 0L..MAX_EPOCH_MILLIS) { "Next renewal date out of supported range." }
            val docRef = userSubscriptionsCollection(uid).document(subscription.id)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "targetDateEpochMillis" to nextDate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(nextDate)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateStatus(
        userId: String,
        subscriptionId: String,
        status: SubscriptionStatus
    ): Result<Unit> {
        var docPath = "users/$userId/subscriptions/$subscriptionId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(subscriptionId.isNotBlank()) { "Subscription ID must not be blank." }
            val docRef = userSubscriptionsCollection(uid).document(subscriptionId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSubscription(userId: String, subscriptionId: String): Result<Unit> {
        var docPath = "users/$userId/subscriptions/$subscriptionId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            require(subscriptionId.isNotBlank()) { "Subscription ID must not be blank." }
            val docRef = userSubscriptionsCollection(uid).document(subscriptionId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private companion object {
        const val MAX_EPOCH_MILLIS = 4_102_444_800_000L
    }
}
