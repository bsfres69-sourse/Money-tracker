package com.example

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.autotrack.AutoTrackPreferences
import com.example.autotrack.BankNotificationParser
import com.example.autotrack.ParsedBankTransaction
import com.example.data.BudgetAdvisorRepository
import com.example.data.ExpenseRepository
import com.example.data.attemptAutoSignIn
import com.example.data.authStateFlow
import com.example.data.configureAppCheck
import com.example.data.isFirebaseConfigured
import com.example.data.signOut
import com.example.model.Expense
import com.example.ui.BudgetViewModel
import com.example.ui.components.AddEditExpenseSheet
import com.example.ui.components.AutoTrackSettingsDialog
import com.example.ui.components.BudgetSettingsDialog
import com.example.ui.screens.AdviceScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ExpensesScreen
import com.example.ui.screens.OverviewScreen
import com.example.ui.theme.KopilkaTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

private enum class AppTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    OVERVIEW(
        labelRes = R.string.nav_overview,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "tab_overview"
    ),
    EXPENSES(
        labelRes = R.string.nav_expenses,
        selectedIcon = Icons.AutoMirrored.Rounded.ReceiptLong,
        unselectedIcon = Icons.AutoMirrored.Outlined.ReceiptLong,
        testTag = "tab_expenses"
    ),
    ADVICE(
        labelRes = R.string.nav_advice,
        selectedIcon = Icons.Rounded.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "tab_advice"
    )
}

class MainActivity : ComponentActivity() {
    private val sharedTransactionState = mutableStateOf<ParsedBankTransaction?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure App Check with launch intent before Compose UI, ViewModels, or Firebase calls.
        configureAppCheck(this, intent)
        handleSharedTextIntent(intent)

        enableEdgeToEdge()
        setContent {
            KopilkaTheme {
                AppContent(
                    incomingSharedTransaction = sharedTransactionState.value,
                    onConsumeSharedTransaction = { sharedTransactionState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSharedTextIntent(intent)
    }

    private fun handleSharedTextIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/plain") == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                val parsed = BankNotificationParser.parse("", null, sharedText)
                if (parsed != null) {
                    sharedTransactionState.value = parsed
                }
            }
        }
    }
}

@Composable
private fun AppContent(
    incomingSharedTransaction: ParsedBankTransaction?,
    onConsumeSharedTransaction: () -> Unit
) {
    val context = LocalContext.current
    val cloudAvailable = remember(context) { isFirebaseConfigured(context) }

    if (!cloudAvailable) {
        MainBudgetShell(
            currentUserId = "local_user",
            userDisplayName = null,
            isCloudMode = false,
            incomingSharedTransaction = incomingSharedTransaction,
            onConsumeSharedTransaction = onConsumeSharedTransaction,
            onSignOut = {}
        )
        return
    }

    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val auth = remember { Firebase.auth }
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            MainBudgetShell(
                currentUserId = user.uid,
                userDisplayName = user.displayName,
                isCloudMode = true,
                incomingSharedTransaction = incomingSharedTransaction,
                onConsumeSharedTransaction = onConsumeSharedTransaction,
                onSignOut = {
                    signOut(
                        credentialManager = credentialManager,
                        scope = scope
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainBudgetShell(
    currentUserId: String,
    userDisplayName: String?,
    isCloudMode: Boolean,
    incomingSharedTransaction: ParsedBankTransaction?,
    onConsumeSharedTransaction: () -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val viewModel: BudgetViewModel = viewModel(
        key = "${currentUserId}_$isCloudMode",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val repo = if (isCloudMode) ExpenseRepository.create(app) else ExpenseRepository.local(app)
                BudgetViewModel(
                    repository = repo,
                    advisorRepository = BudgetAdvisorRepository(),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val selectedMonth by viewModel.selectedMonth.collectAsStateWithLifecycle()
    val overviewState by viewModel.overviewState.collectAsStateWithLifecycle()
    val filteredExpensesState by viewModel.filteredExpensesState.collectAsStateWithLifecycle()
    val settings by viewModel.budgetSettingsState.collectAsStateWithLifecycle()
    val selectedCategoryFilter by viewModel.selectedCategoryFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val aiReportState by viewModel.aiReportState.collectAsStateWithLifecycle()
    val aiChatState by viewModel.aiChatState.collectAsStateWithLifecycle()

    val pendingTransactions by AutoTrackPreferences.pendingFlow.collectAsStateWithLifecycle()
    val lastCapturedSummary by AutoTrackPreferences.lastSummaryFlow.collectAsStateWithLifecycle()
    var hasNotificationAccess by remember {
        mutableStateOf(AutoTrackPreferences.isNotificationAccessGranted(context))
    }
    var isAutoTrackEnabled by remember {
        mutableStateOf(AutoTrackPreferences.isAutoTrackEnabled(context))
    }
    var isAutoSaveImmediate by remember {
        mutableStateOf(AutoTrackPreferences.isAutoSaveImmediate(context))
    }

    var currentTab by remember { mutableStateOf(AppTab.OVERVIEW) }
    var showExpenseSheet by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var prefilledTransaction by remember { mutableStateOf<ParsedBankTransaction?>(null) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var showAutoTrackDialog by remember { mutableStateOf(false) }

    LaunchedEffect(incomingSharedTransaction) {
        if (incomingSharedTransaction != null) {
            editingExpense = null
            prefilledTransaction = incomingSharedTransaction
            showExpenseSheet = true
            onConsumeSharedTransaction()
        }
    }

    DisposableEffect(lifecycleOwner, currentUserId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = AutoTrackPreferences.isNotificationAccessGranted(context)
                isAutoTrackEnabled = AutoTrackPreferences.isAutoTrackEnabled(context)
                isAutoSaveImmediate = AutoTrackPreferences.isAutoSaveImmediate(context)
                viewModel.syncPendingIfImmediate(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openSystemNotificationSettings: () -> Unit = {
        val primaryIntent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(primaryIntent)
        } catch (_: ActivityNotFoundException) {
            try {
                val fallbackIntent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackIntent)
            } catch (_: Exception) {
                uiScope.launch {
                    snackbarHostState.showSnackbar("Откройте доступ к уведомлениям в настройках Android")
                }
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    BackHandler(enabled = currentTab != AppTab.OVERVIEW) {
        currentTab = AppTab.OVERVIEW
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                    },
                    actions = {
                        if (isCloudMode) {
                            if (!userDisplayName.isNullOrBlank()) {
                                Text(
                                    text = userDisplayName.substringBefore(" "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                            }
                            IconButton(
                                onClick = onSignOut,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("sign_out_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                                    contentDescription = stringResource(R.string.cd_sign_out)
                                )
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.padding(end = 12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.mode_local_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (currentTab != AppTab.ADVICE) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            editingExpense = null
                            prefilledTransaction = null
                            showExpenseSheet = true
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.cd_add_expense)
                            )
                        },
                        text = { Text("Трата") },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_add_expense")
                    )
                } else {
                    FloatingActionButton(
                        onClick = {
                            editingExpense = null
                            prefilledTransaction = null
                            showExpenseSheet = true
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_add_expense_mini")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.cd_add_expense)
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        AppTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (currentTab) {
                        AppTab.OVERVIEW -> {
                            OverviewScreen(
                                overviewState = overviewState,
                                selectedMonth = selectedMonth,
                                hasNotificationAccess = hasNotificationAccess,
                                isAutoTrackEnabled = isAutoTrackEnabled,
                                lastCapturedSummary = lastCapturedSummary,
                                pendingTransactions = pendingTransactions,
                                onPreviousMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onOpenSettings = { showBudgetDialog = true },
                                onOpenSystemNotificationSettings = openSystemNotificationSettings,
                                onOpenAutoTrackSettings = { showAutoTrackDialog = true },
                                onApprovePending = { viewModel.approvePendingTransaction(context, it) },
                                onDismissPending = { viewModel.dismissPendingTransaction(context, it) },
                                onAddExpense = {
                                    editingExpense = null
                                    prefilledTransaction = null
                                    showExpenseSheet = true
                                },
                                onEditExpense = { exp ->
                                    editingExpense = exp
                                    prefilledTransaction = null
                                    showExpenseSheet = true
                                },
                                onSeeAllExpenses = { currentTab = AppTab.EXPENSES },
                                onOpenAdvice = { currentTab = AppTab.ADVICE }
                            )
                        }

                        AppTab.EXPENSES -> {
                            ExpensesScreen(
                                expensesState = filteredExpensesState,
                                settings = settings,
                                selectedMonth = selectedMonth,
                                selectedCategoryFilter = selectedCategoryFilter,
                                searchQuery = searchQuery,
                                pendingTransactions = pendingTransactions,
                                onApprovePending = { viewModel.approvePendingTransaction(context, it) },
                                onDismissPending = { viewModel.dismissPendingTransaction(context, it) },
                                onPreviousMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onOpenSettings = { showBudgetDialog = true },
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onSelectCategoryFilter = viewModel::selectCategoryFilter,
                                onAddExpense = {
                                    editingExpense = null
                                    prefilledTransaction = null
                                    showExpenseSheet = true
                                },
                                onEditExpense = { exp ->
                                    editingExpense = exp
                                    prefilledTransaction = null
                                    showExpenseSheet = true
                                },
                                onDeleteExpense = viewModel::deleteExpense
                            )
                        }

                        AppTab.ADVICE -> {
                            AdviceScreen(
                                overviewState = overviewState,
                                selectedMonth = selectedMonth,
                                aiReportState = aiReportState,
                                aiChatState = aiChatState,
                                onPreviousMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onOpenSettings = { showBudgetDialog = true },
                                onGenerateAiReport = viewModel::generateAiReport,
                                onAskQuestion = viewModel::askAiQuestion
                            )
                        }
                    }
                }
            }
        }
    }

    if (showExpenseSheet) {
        val currentEditing = editingExpense
        AddEditExpenseSheet(
            editingExpense = currentEditing,
            prefilledTransaction = prefilledTransaction,
            currency = settings.currency(),
            isSaving = isSaving,
            onDismiss = {
                showExpenseSheet = false
                editingExpense = null
                prefilledTransaction = null
            },
            onSave = { title, amount, category, note, spentAtMillis ->
                viewModel.saveExpense(
                    editingExpenseId = currentEditing?.id,
                    title = title,
                    amount = amount,
                    category = category,
                    note = note,
                    spentAtMillis = spentAtMillis,
                    onDone = {
                        showExpenseSheet = false
                        editingExpense = null
                        prefilledTransaction = null
                    }
                )
            },
            onDelete = currentEditing?.let { exp ->
                {
                    viewModel.deleteExpense(exp.id)
                    showExpenseSheet = false
                    editingExpense = null
                    prefilledTransaction = null
                }
            }
        )
    }

    if (showBudgetDialog) {
        BudgetSettingsDialog(
            currentSettings = settings,
            isSaving = isSaving,
            onDismiss = { showBudgetDialog = false },
            onSave = { limit, goal, currency ->
                viewModel.saveBudgetSettings(
                    monthlyLimit = limit,
                    savingsGoal = goal,
                    currency = currency,
                    onDone = { showBudgetDialog = false }
                )
            }
        )
    }

    if (showAutoTrackDialog) {
        AutoTrackSettingsDialog(
            hasNotificationAccess = hasNotificationAccess,
            isAutoTrackEnabled = isAutoTrackEnabled,
            isAutoSaveImmediate = isAutoSaveImmediate,
            onToggleAutoTrack = { enabled ->
                isAutoTrackEnabled = enabled
                AutoTrackPreferences.setAutoTrackEnabled(context, enabled)
            },
            onToggleAutoSaveImmediate = { immediate ->
                isAutoSaveImmediate = immediate
                AutoTrackPreferences.setAutoSaveImmediate(context, immediate)
                if (immediate) {
                    viewModel.syncPendingIfImmediate(context)
                }
            },
            onOpenSystemSettings = openSystemNotificationSettings,
            onDismiss = { showAutoTrackDialog = false }
        )
    }
}
