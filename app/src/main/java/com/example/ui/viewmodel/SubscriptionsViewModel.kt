package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.SubscriptionDraft
import com.example.data.SubscriptionRepository
import com.example.data.model.DateType
import com.example.data.model.Subscription
import com.example.data.model.SubscriptionCategory
import com.example.data.model.SubscriptionStatus
import com.example.reminders.ReminderScheduler
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SubscriptionsUiState {
    data object Loading : SubscriptionsUiState
    data class Success(val subscriptions: List<Subscription>) : SubscriptionsUiState
    data class Error(val message: String) : SubscriptionsUiState
}

enum class VaultFilter(val label: String) {
    ALL("All"),
    DUE_SOON("Due in 14d"),
    RENEWALS("Renewals"),
    EXPIRATIONS("Expirations"),
    PAUSED("Paused/Ended")
}

enum class SortOption(val label: String) {
    NEXT_DATE("Soonest date"),
    HIGHEST_COST("Highest cost"),
    NAME_AZ("Name A–Z")
}

data class VaultFiltersState(
    val query: String = "",
    val filter: VaultFilter = VaultFilter.ALL,
    val category: SubscriptionCategory? = null,
    val sortOption: SortOption = SortOption.NEXT_DATE
)

class SubscriptionsViewModel(
    private val repository: SubscriptionRepository,
    private val currentUserId: String,
    private val reminderScheduler: ReminderScheduler
) : ViewModel() {

    private val _filters = MutableStateFlow(VaultFiltersState())
    val filters: StateFlow<VaultFiltersState> = _filters.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarMessages = _snackbarMessages.asSharedFlow()

    val rawSubscriptionsState: StateFlow<SubscriptionsUiState> =
        repository.observeSubscriptions(currentUserId)
            .onEach { list ->
                reminderScheduler.syncReminders(list)
            }
            .map<List<Subscription>, SubscriptionsUiState> { list ->
                SubscriptionsUiState.Success(list.sortedBy { it.targetDateEpochMillis })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing subscriptions", rootError)
                emit(
                    SubscriptionsUiState.Error(
                        rootError.localizedMessage ?: "Failed to sync subscriptions."
                    )
                )
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = SubscriptionsUiState.Loading
            )

    val filteredSubscriptions: StateFlow<List<Subscription>> = combine(
        rawSubscriptionsState,
        filters
    ) { state, filterState ->
        val items = (state as? SubscriptionsUiState.Success)?.subscriptions.orEmpty()
        val query = filterState.query.trim().lowercase()

        items.filter { sub ->
            val matchesQuery = query.isEmpty() ||
                sub.name.lowercase().contains(query) ||
                sub.appName.lowercase().contains(query) ||
                sub.websiteUrl.lowercase().contains(query) ||
                sub.notes.lowercase().contains(query)

            val matchesCategory = filterState.category == null ||
                sub.parsedCategory() == filterState.category

            val matchesFilter = when (filterState.filter) {
                VaultFilter.ALL -> sub.parsedStatus() == SubscriptionStatus.ACTIVE
                VaultFilter.DUE_SOON -> sub.parsedStatus() == SubscriptionStatus.ACTIVE &&
                    sub.daysUntilTarget() <= 14
                VaultFilter.RENEWALS -> sub.parsedStatus() == SubscriptionStatus.ACTIVE &&
                    sub.parsedDateType() == DateType.RENEWAL
                VaultFilter.EXPIRATIONS -> sub.parsedStatus() == SubscriptionStatus.ACTIVE &&
                    sub.parsedDateType() == DateType.EXPIRATION
                VaultFilter.PAUSED -> sub.parsedStatus() != SubscriptionStatus.ACTIVE
            }

            matchesQuery && matchesCategory && matchesFilter
        }.let { filtered ->
            when (filterState.sortOption) {
                SortOption.NEXT_DATE -> filtered.sortedBy { it.targetDateEpochMillis }
                SortOption.HIGHEST_COST -> filtered.sortedByDescending { it.monthlyEquivalentPrice() }
                SortOption.NAME_AZ -> filtered.sortedBy { it.name.lowercase() }
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList()
    )

    fun updateSearchQuery(query: String) {
        _filters.value = _filters.value.copy(query = query)
    }

    fun updateFilter(filter: VaultFilter) {
        _filters.value = _filters.value.copy(filter = filter)
    }

    fun updateCategory(category: SubscriptionCategory?) {
        _filters.value = _filters.value.copy(category = category)
    }

    fun updateSort(sortOption: SortOption) {
        _filters.value = _filters.value.copy(sortOption = sortOption)
    }

    fun clearFilters() {
        _filters.value = VaultFiltersState()
    }

    fun saveSubscription(
        editingId: String?,
        draft: SubscriptionDraft,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            val result = if (editingId.isNullOrBlank()) {
                repository.addSubscription(currentUserId, draft).map { Unit }
            } else {
                repository.updateSubscription(currentUserId, editingId, draft)
            }
            _isSaving.value = false
            result.onSuccess {
                _snackbarMessages.tryEmit(
                    if (editingId.isNullOrBlank()) "Added ${draft.name}" else "Updated ${draft.name}"
                )
                onComplete()
            }.onFailure { error ->
                _snackbarMessages.tryEmit(
                    error.localizedMessage ?: "Couldn't save subscription."
                )
            }
        }
    }

    fun toggleReminder(subscription: Subscription) {
        val nextEnabled = !subscription.reminderEnabled
        viewModelScope.launch {
            repository.toggleReminder(
                userId = currentUserId,
                subscriptionId = subscription.id,
                enabled = nextEnabled,
                daysBefore = subscription.reminderDaysBefore
            ).onSuccess {
                if (nextEnabled) {
                    reminderScheduler.scheduleForSubscription(
                        subscription.copy(reminderEnabled = true)
                    )
                    _snackbarMessages.tryEmit("Reminder enabled for ${subscription.name}")
                } else {
                    reminderScheduler.cancelForSubscription(subscription.id)
                    _snackbarMessages.tryEmit("Reminder muted for ${subscription.name}")
                }
            }.onFailure { error ->
                _snackbarMessages.tryEmit(
                    error.localizedMessage ?: "Couldn't update reminder."
                )
            }
        }
    }

    fun advanceRenewalDate(subscription: Subscription) {
        viewModelScope.launch {
            repository.advanceRenewalDate(currentUserId, subscription)
                .onSuccess {
                    _snackbarMessages.tryEmit("Advanced ${subscription.name} to next billing date")
                }
                .onFailure { error ->
                    _snackbarMessages.tryEmit(
                        error.localizedMessage ?: "Couldn't advance date."
                    )
                }
        }
    }

    fun updateStatus(subscription: Subscription, status: SubscriptionStatus) {
        viewModelScope.launch {
            repository.updateStatus(currentUserId, subscription.id, status)
                .onSuccess {
                    if (status != SubscriptionStatus.ACTIVE) {
                        reminderScheduler.cancelForSubscription(subscription.id)
                    }
                    _snackbarMessages.tryEmit("${subscription.name} marked ${status.label.lowercase()}")
                }
                .onFailure { error ->
                    _snackbarMessages.tryEmit(
                        error.localizedMessage ?: "Couldn't update status."
                    )
                }
        }
    }

    fun deleteSubscription(subscription: Subscription, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteSubscription(currentUserId, subscription.id)
                .onSuccess {
                    reminderScheduler.cancelForSubscription(subscription.id)
                    _snackbarMessages.tryEmit("Deleted ${subscription.name}")
                    onDeleted()
                }
                .onFailure { error ->
                    _snackbarMessages.tryEmit(
                        error.localizedMessage ?: "Couldn't delete subscription."
                    )
                }
        }
    }

    fun sendTestReminder(subscription: Subscription) {
        val sent = reminderScheduler.sendTestNotificationNow(subscription)
        if (sent) {
            _snackbarMessages.tryEmit("Test reminder sent for ${subscription.name}")
        } else {
            _snackbarMessages.tryEmit("Enable notifications to receive reminder alerts")
        }
    }

    fun clearLocalRemindersOnSignOut() {
        reminderScheduler.cancelAllReminders()
    }

    private companion object {
        const val TAG = "SubscriptionsVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
