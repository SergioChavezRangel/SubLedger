package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.auth.signOutUser
import com.example.data.model.CurrencyOption
import com.example.data.model.Subscription
import com.example.data.model.SubscriptionCategory
import com.example.data.model.SubscriptionStatus
import com.example.reminders.ReminderScheduler
import com.example.reminders.SubscriptionReminderWorker
import com.example.ui.components.EmptyVaultCard
import com.example.ui.components.LedgerHeroCard
import com.example.ui.components.NotificationPermissionBanner
import com.example.ui.components.SubscriptionCard
import com.example.ui.components.categoryIcon
import com.example.ui.components.formatMoney
import com.example.ui.viewmodel.SortOption
import com.example.ui.viewmodel.SubscriptionsUiState
import com.example.ui.viewmodel.SubscriptionsViewModel
import com.example.ui.viewmodel.VaultFilter
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

private enum class DashboardTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    VAULT(R.string.nav_vault, Icons.Filled.EventRepeat, Icons.Outlined.EventRepeat),
    REMINDERS(R.string.nav_reminders, Icons.Filled.Notifications, Icons.Outlined.Notifications),
    ACCOUNT(R.string.nav_account, Icons.Filled.AccountCircle, Icons.Outlined.AccountCircle)
}

@Composable
fun SubscriptionsDashboardScreen(
    viewModel: SubscriptionsViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.rawSubscriptionsState.collectAsStateWithLifecycle()
    val filteredSubs by viewModel.filteredSubscriptions.collectAsStateWithLifecycle()
    val filterState by viewModel.filters.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(DashboardTab.VAULT) }
    var showAddEditSheet by remember { mutableStateOf(false) }
    var editingSubscription by remember { mutableStateOf<Subscription?>(null) }
    var selectedSubscriptionId by remember { mutableStateOf<String?>(null) }
    var hasNotificationPermission by remember {
        mutableStateOf(SubscriptionReminderWorker.hasNotificationPermission(context))
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || SubscriptionReminderWorker.hasNotificationPermission(context)
        scope.launch {
            snackbarHostState.showSnackbar(
                if (hasNotificationPermission) "Reminder notifications enabled"
                else "Notifications denied — you can enable them in Android settings"
            )
        }
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Handle system Back on secondary tabs to return to Vault
    BackHandler(enabled = currentTab != DashboardTab.VAULT) {
        currentTab = DashboardTab.VAULT
    }

    val allSubscriptions = (uiState as? SubscriptionsUiState.Success)?.subscriptions.orEmpty()
    val selectedSubscription = remember(allSubscriptions, selectedSubscriptionId) {
        allSubscriptions.firstOrNull { it.id == selectedSubscriptionId }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isWideScreen = maxWidth >= 680.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (isWideScreen) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxHeight()
                        .statusBarsPadding()
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    DashboardTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == tab) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = stringResource(tab.labelRes)
                                )
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                            modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                floatingActionButton = {
                    if (currentTab != DashboardTab.ACCOUNT) {
                        ExtendedFloatingActionButton(
                            onClick = {
                                editingSubscription = null
                                showAddEditSheet = true
                            },
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = RoundedCornerShape(18.dp),
                            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            text = { Text(stringResource(R.string.add_subscription)) },
                            modifier = Modifier.testTag("add_subscription_fab")
                        )
                    }
                },
                bottomBar = {
                    if (!isWideScreen) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            DashboardTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentTab == tab,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (currentTab == tab) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag("nav_bar_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 880.dp)

                    when (currentTab) {
                        DashboardTab.VAULT -> VaultTabContent(
                            uiState = uiState,
                            allSubscriptions = allSubscriptions,
                            filteredSubscriptions = filteredSubs,
                            query = filterState.query,
                            selectedFilter = filterState.filter,
                            selectedCategory = filterState.category,
                            sortOption = filterState.sortOption,
                            hasNotificationPermission = hasNotificationPermission,
                            onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                            onQueryChange = viewModel::updateSearchQuery,
                            onFilterSelect = viewModel::updateFilter,
                            onCategorySelect = viewModel::updateCategory,
                            onSortSelect = viewModel::updateSort,
                            onClearFilters = viewModel::clearFilters,
                            onAddClick = {
                                editingSubscription = null
                                showAddEditSheet = true
                            },
                            onSubscriptionClick = { selectedSubscriptionId = it.id },
                            onToggleReminder = { sub ->
                                if (!sub.reminderEnabled && !hasNotificationPermission) {
                                    requestNotificationPermissionIfNeeded()
                                }
                                viewModel.toggleReminder(sub)
                            },
                            onOpenWebsite = { sub ->
                                val opened = ReminderScheduler.openWebsite(context, sub.websiteUrl)
                                if (!opened) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Couldn't open link: ${sub.websiteUrl}")
                                    }
                                }
                            },
                            modifier = contentModifier
                        )

                        DashboardTab.REMINDERS -> RemindersTabContent(
                            uiState = uiState,
                            subscriptions = allSubscriptions,
                            hasNotificationPermission = hasNotificationPermission,
                            onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                            onSubscriptionClick = { selectedSubscriptionId = it.id },
                            onToggleReminder = { sub ->
                                if (!sub.reminderEnabled && !hasNotificationPermission) {
                                    requestNotificationPermissionIfNeeded()
                                }
                                viewModel.toggleReminder(sub)
                            },
                            onOpenWebsite = { sub ->
                                ReminderScheduler.openWebsite(context, sub.websiteUrl)
                            },
                            modifier = contentModifier
                        )

                        DashboardTab.ACCOUNT -> AccountTabContent(
                            subscriptions = allSubscriptions,
                            hasNotificationPermission = hasNotificationPermission,
                            onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
                            onSignOut = {
                                signOutUser(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onBeforeSignOut = {
                                        viewModel.clearLocalRemindersOnSignOut()
                                    }
                                )
                            },
                            modifier = contentModifier
                        )
                    }
                }
            }
        }
    }

    if (showAddEditSheet) {
        AddEditSubscriptionSheet(
            existing = editingSubscription,
            isSaving = isSaving,
            hasNotificationPermission = hasNotificationPermission,
            onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
            onDismiss = {
                showAddEditSheet = false
                editingSubscription = null
            },
            onSave = { draft ->
                viewModel.saveSubscription(
                    editingId = editingSubscription?.id,
                    draft = draft,
                    onComplete = {
                        showAddEditSheet = false
                        editingSubscription = null
                    }
                )
            }
        )
    }

    if (selectedSubscription != null) {
        SubscriptionDetailSheet(
            subscription = selectedSubscription,
            onDismiss = { selectedSubscriptionId = null },
            onEdit = {
                editingSubscription = selectedSubscription
                selectedSubscriptionId = null
                showAddEditSheet = true
            },
            onDelete = {
                val target = selectedSubscription
                selectedSubscriptionId = null
                viewModel.deleteSubscription(target)
            },
            onToggleReminder = {
                if (!selectedSubscription.reminderEnabled && !hasNotificationPermission) {
                    requestNotificationPermissionIfNeeded()
                }
                viewModel.toggleReminder(selectedSubscription)
            },
            onAdvanceRenewal = {
                viewModel.advanceRenewalDate(selectedSubscription)
            },
            onOpenWebsite = {
                val opened = ReminderScheduler.openWebsite(context, selectedSubscription.websiteUrl)
                if (!opened) {
                    scope.launch {
                        snackbarHostState.showSnackbar("Couldn't open link")
                    }
                }
            },
            onAddToCalendar = {
                val opened = ReminderScheduler.openCalendarEvent(context, selectedSubscription)
                if (!opened) {
                    scope.launch {
                        snackbarHostState.showSnackbar("No calendar app found on this device")
                    }
                }
            },
            onSendTestReminder = {
                if (!hasNotificationPermission) {
                    requestNotificationPermissionIfNeeded()
                }
                viewModel.sendTestReminder(selectedSubscription)
            },
            onUrlCopied = {
                scope.launch { snackbarHostState.showSnackbar("Website URL copied") }
            }
        )
    }
}

@Composable
private fun VaultTabContent(
    uiState: SubscriptionsUiState,
    allSubscriptions: List<Subscription>,
    filteredSubscriptions: List<Subscription>,
    query: String,
    selectedFilter: VaultFilter,
    selectedCategory: SubscriptionCategory?,
    sortOption: SortOption,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onQueryChange: (String) -> Unit,
    onFilterSelect: (VaultFilter) -> Unit,
    onCategorySelect: (SubscriptionCategory?) -> Unit,
    onSortSelect: (SortOption) -> Unit,
    onClearFilters: () -> Unit,
    onAddClick: () -> Unit,
    onSubscriptionClick: (Subscription) -> Unit,
    onToggleReminder: (Subscription) -> Unit,
    onOpenWebsite: (Subscription) -> Unit,
    modifier: Modifier = Modifier
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Renewals, expirations & links",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Box {
                    OutlinedButton(
                        onClick = { sortMenuExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("sort_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Sort,
                            contentDescription = "Sort subscriptions",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(sortOption.label, style = MaterialTheme.typography.labelMedium)
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        SortOption.entries.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt.label) },
                                onClick = {
                                    onSortSelect(opt)
                                    sortMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }

        if (!hasNotificationPermission && allSubscriptions.isNotEmpty()) {
            item {
                NotificationPermissionBanner(onRequestPermission = onRequestNotificationPermission)
            }
        }

        item {
            LedgerHeroCard(subscriptions = allSubscriptions)
        }

        if (allSubscriptions.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text(stringResource(R.string.search_subscriptions_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("search_subscriptions_input")
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VaultFilter.entries.forEach { f ->
                            FilterChip(
                                selected = selectedFilter == f,
                                onClick = { onFilterSelect(f) },
                                label = { Text(f.label) },
                                modifier = Modifier.testTag("filter_chip_${f.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { onCategorySelect(null) },
                            label = { Text("All categories") }
                        )
                        SubscriptionCategory.entries.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = {
                                    onCategorySelect(if (selectedCategory == cat) null else cat)
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = categoryIcon(cat),
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(cat.label) }
                            )
                        }
                    }
                }
            }
        }

        when (uiState) {
            is SubscriptionsUiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            is SubscriptionsUiState.Error -> {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uiState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            is SubscriptionsUiState.Success -> {
                if (allSubscriptions.isEmpty()) {
                    item {
                        EmptyVaultCard(onAddClick = onAddClick)
                    }
                } else if (filteredSubscriptions.isEmpty()) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "No matching subscriptions",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "Try adjusting your search or filter chips.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(onClick = onClearFilters) {
                                    Text("Reset filters")
                                }
                            }
                        }
                    }
                } else {
                    items(filteredSubscriptions, key = { it.id }) { sub ->
                        SubscriptionCard(
                            subscription = sub,
                            onClick = { onSubscriptionClick(sub) },
                            onToggleReminder = { onToggleReminder(sub) },
                            onOpenWebsite = { onOpenWebsite(sub) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemindersTabContent(
    uiState: SubscriptionsUiState,
    subscriptions: List<Subscription>,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onSubscriptionClick: (Subscription) -> Unit,
    onToggleReminder: (Subscription) -> Unit,
    onOpenWebsite: (Subscription) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeSubs = remember(subscriptions) {
        subscriptions
            .filter { it.parsedStatus() == SubscriptionStatus.ACTIVE }
            .sortedBy { it.targetDateEpochMillis }
    }
    val overdueOrToday = activeSubs.filter { it.daysUntilTarget() <= 0 }
    val nextWeek = activeSubs.filter { it.daysUntilTarget() in 1..7 }
    val nextMonth = activeSubs.filter { it.daysUntilTarget() in 8..30 }
    val later = activeSubs.filter { it.daysUntilTarget() > 30 }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Upcoming Timeline",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Manage renewal and expiration alerts",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!hasNotificationPermission) {
            item {
                NotificationPermissionBanner(onRequestPermission = onRequestNotificationPermission)
            }
        }

        if (uiState is SubscriptionsUiState.Loading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (activeSubs.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = stringResource(R.string.empty_reminders_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.empty_reminders_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            val sections = listOf(
                "Due Today & Overdue" to overdueOrToday,
                "Next 7 Days" to nextWeek,
                "Next 30 Days" to nextMonth,
                "Later" to later
            ).filter { it.second.isNotEmpty() }

            sections.forEach { (title, list) ->
                item(key = "header_$title") {
                    Text(
                        text = "$title (${list.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(list, key = { "rem_${it.id}" }) { sub ->
                    SubscriptionCard(
                        subscription = sub,
                        onClick = { onSubscriptionClick(sub) },
                        onToggleReminder = { onToggleReminder(sub) },
                        onOpenWebsite = { onOpenWebsite(sub) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountTabContent(
    subscriptions: List<Subscription>,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val user = Firebase.auth.currentUser
    val activeSubs = subscriptions.filter { it.parsedStatus() == SubscriptionStatus.ACTIVE }
    val primaryCurrency = activeSubs
        .groupingBy { it.currency }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key ?: CurrencyOption.USD.code
    val totalMonthly = activeSubs
        .filter { it.currency == primaryCurrency }
        .sumOf { it.monthlyEquivalentPrice() }

    val categoryBreakdown = activeSubs
        .filter { it.currency == primaryCurrency }
        .groupBy { it.parsedCategory() }
        .mapValues { (_, list) -> list.sumOf { it.monthlyEquivalentPrice() } }
        .entries
        .sortedByDescending { it.value }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Account & Insights",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = (user?.displayName?.firstOrNull()
                                ?: user?.email?.firstOrNull()
                                ?: 'U').uppercaseChar().toString(),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = user?.displayName?.takeIf { it.isNotBlank() } ?: "Signed-in User",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = user?.email ?: "Synced with Google Cloud",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        text = "Monthly spend by category",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    if (categoryBreakdown.isEmpty() || totalMonthly <= 0.0) {
                        Text(
                            text = "Add subscription prices to see your category breakdown.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        categoryBreakdown.forEach { (category, monthlyCost) ->
                            val share = (monthlyCost / totalMonthly).toFloat().coerceIn(0f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = categoryIcon(category),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = category.label,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                    Text(
                                        text = "${formatMoney(monthlyCost, primaryCurrency)}/mo",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { share },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!hasNotificationPermission) {
            item {
                NotificationPermissionBanner(onRequestPermission = onRequestNotificationPermission)
            }
        }

        item {
            Button(
                onClick = onSignOut,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("sign_out_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.sign_out))
            }
        }
    }
}
