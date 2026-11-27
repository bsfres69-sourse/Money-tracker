package com.example.ui

import android.content.Context
import android.util.Log
import com.example.autotrack.AutoTrackPreferences
import com.example.autotrack.CapturedTransaction
import com.example.data.BudgetAdvisorRepository
import com.example.data.ExpenseRepository
import com.example.model.AiBudgetReport
import com.example.model.BudgetSettings
import com.example.model.CurrencyOption
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.InstantInsight
import com.example.model.UiState
import com.example.ui.components.formatMonthYearRu
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.Calendar

data class MonthKey(val year: Int, val monthZeroBased: Int) {
    fun shift(deltaMonths: Int): MonthKey {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthZeroBased)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, deltaMonths)
        }
        return MonthKey(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH))
    }

    fun contains(epochMillis: Long): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = epochMillis }
        return cal.get(Calendar.YEAR) == year && cal.get(Calendar.MONTH) == monthZeroBased
    }

    fun labelRu(): String = formatMonthYearRu(year, monthZeroBased)

    companion object {
        fun current(): MonthKey {
            val cal = Calendar.getInstance()
            return MonthKey(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH))
        }
    }
}

data class CategorySlice(
    val category: ExpenseCategory,
    val amount: Double,
    val shareFraction: Float
)

data class BudgetOverviewSummary(
    val monthExpenses: List<Expense>,
    val totalSpent: Double,
    val settings: BudgetSettings,
    val remaining: Double,
    val progressFraction: Float,
    val safeDailyBudget: Double,
    val categorySlices: List<CategorySlice>,
    val instantInsights: List<InstantInsight>
)

class BudgetViewModel(
    private val repository: ExpenseRepository,
    private val advisorRepository: BudgetAdvisorRepository,
    private val currentUserId: String
) : ViewModel() {

    private val _selectedMonth = MutableStateFlow(MonthKey.current())
    val selectedMonth: StateFlow<MonthKey> = _selectedMonth.asStateFlow()

    private val _selectedCategoryFilter = MutableStateFlow<ExpenseCategory?>(null)
    val selectedCategoryFilter: StateFlow<ExpenseCategory?> = _selectedCategoryFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _aiReportState = MutableStateFlow<UiState<AiBudgetReport>?>(null)
    val aiReportState: StateFlow<UiState<AiBudgetReport>?> = _aiReportState.asStateFlow()

    private val _aiChatState = MutableStateFlow<UiState<String>?>(null)
    val aiChatState: StateFlow<UiState<String>?> = _aiChatState.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var aiReportJob: Job? = null
    private var aiChatJob: Job? = null
    private val pendingSyncMutex = Mutex()

    val expensesState: StateFlow<UiState<List<Expense>>> = repository.observeExpenses(currentUserId)
        .map<List<Expense>, UiState<List<Expense>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing expenses", rootError)
            emit(UiState.Error(rootError.localizedMessage ?: "Не удалось загрузить расходы"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val budgetSettingsState: StateFlow<BudgetSettings> = repository.observeBudgetSettings(currentUserId)
        .map { it ?: BudgetSettings(userId = currentUserId) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing budget settings", firestoreError ?: error)
            emit(BudgetSettings(userId = currentUserId))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = BudgetSettings(userId = currentUserId)
        )

    val overviewState: StateFlow<UiState<BudgetOverviewSummary>> = combine(
        expensesState,
        budgetSettingsState,
        _selectedMonth
    ) { expState, settings, month ->
        when (expState) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> UiState.Error(expState.message)
            is UiState.Success -> {
                val monthList = expState.data.filter { month.contains(it.spentAtMillis) }
                val total = monthList.sumOf { it.amount }
                val limit = settings.monthlyLimit.coerceAtLeast(1.0)
                val remaining = limit - total
                val progress = (total / limit).toFloat().coerceIn(0f, 1.5f)

                val nowCal = Calendar.getInstance()
                val daysInMonth = Calendar.getInstance().apply {
                    set(Calendar.YEAR, month.year)
                    set(Calendar.MONTH, month.monthZeroBased)
                    set(Calendar.DAY_OF_MONTH, 1)
                }.getActualMaximum(Calendar.DAY_OF_MONTH)
                val isCurrent = nowCal.get(Calendar.YEAR) == month.year &&
                    nowCal.get(Calendar.MONTH) == month.monthZeroBased
                val daysLeft = if (isCurrent) {
                    (daysInMonth - nowCal.get(Calendar.DAY_OF_MONTH) + 1).coerceAtLeast(1)
                } else {
                    daysInMonth
                }
                val safeDaily = (remaining.coerceAtLeast(0.0)) / daysLeft

                val slices = monthList.groupBy { it.categoryEnum() }
                    .map { (cat, items) ->
                        val catSum = items.sumOf { it.amount }
                        CategorySlice(
                            category = cat,
                            amount = catSum,
                            shareFraction = if (total > 0.0) (catSum / total).toFloat() else 0f
                        )
                    }
                    .sortedByDescending { it.amount }

                val insights = advisorRepository.buildInstantInsights(
                    monthExpenses = monthList,
                    settings = settings,
                    selectedYear = month.year,
                    selectedMonthZeroBased = month.monthZeroBased
                )

                UiState.Success(
                    BudgetOverviewSummary(
                        monthExpenses = monthList,
                        totalSpent = total,
                        settings = settings,
                        remaining = remaining,
                        progressFraction = progress,
                        safeDailyBudget = safeDaily,
                        categorySlices = slices,
                        instantInsights = insights
                    )
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = UiState.Loading
    )

    val filteredExpensesState: StateFlow<UiState<List<Expense>>> = combine(
        overviewState,
        _selectedCategoryFilter,
        _searchQuery
    ) { overview, categoryFilter, query ->
        when (overview) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> UiState.Error(overview.message)
            is UiState.Success -> {
                val q = query.trim().lowercase()
                val filtered = overview.data.monthExpenses.filter { expense ->
                    val matchesCategory = categoryFilter == null || expense.categoryEnum() == categoryFilter
                    val matchesQuery = q.isEmpty() ||
                        expense.title.lowercase().contains(q) ||
                        expense.note?.lowercase()?.contains(q) == true ||
                        expense.categoryEnum().labelRu.lowercase().contains(q)
                    matchesCategory && matchesQuery
                }
                UiState.Success(filtered)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = UiState.Loading
    )

    fun shiftMonth(delta: Int) {
        _selectedMonth.value = _selectedMonth.value.shift(delta)
        _aiReportState.value = null
    }

    fun selectCategoryFilter(category: ExpenseCategory?) {
        _selectedCategoryFilter.value = if (_selectedCategoryFilter.value == category) null else category
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun saveExpense(
        editingExpenseId: String?,
        title: String,
        amount: Double,
        category: ExpenseCategory,
        note: String?,
        spentAtMillis: Long,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            val result = if (editingExpenseId == null) {
                repository.addExpense(currentUserId, title, amount, category, note, spentAtMillis)
            } else {
                repository.updateExpense(currentUserId, editingExpenseId, title, amount, category, note, spentAtMillis)
            }
            _isSaving.value = false
            result.fold(
                onSuccess = {
                    _snackbarEvents.tryEmit(if (editingExpenseId == null) "Трата добавлена" else "Трата обновлена")
                    onDone()
                },
                onFailure = { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Ошибка при сохранении")
                }
            )
        }
    }

    fun deleteExpense(expenseId: String) {
        viewModelScope.launch {
            val result = repository.deleteExpense(currentUserId, expenseId)
            result.fold(
                onSuccess = { _snackbarEvents.tryEmit("Трата удалена") },
                onFailure = { err -> _snackbarEvents.tryEmit(err.localizedMessage ?: "Не удалось удалить трату") }
            )
        }
    }

    fun approvePendingTransaction(context: Context, item: CapturedTransaction) {
        viewModelScope.launch {
            val result = repository.addExpense(
                userId = currentUserId,
                title = item.title,
                amount = item.amount,
                category = item.category,
                note = "Авто-учёт • ${item.sourceBank}",
                spentAtMillis = item.capturedAtMillis
            )
            result.fold(
                onSuccess = {
                    AutoTrackPreferences.removePending(context, item.id)
                    _snackbarEvents.tryEmit("Добавлено: ${item.title}")
                },
                onFailure = { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Не удалось добавить трату")
                }
            )
        }
    }

    fun dismissPendingTransaction(context: Context, id: String) {
        AutoTrackPreferences.removePending(context, id)
    }

    fun syncPendingIfImmediate(context: Context) {
        val appContext = context.applicationContext
        AutoTrackPreferences.refreshState(appContext)
        if (!AutoTrackPreferences.isAutoSaveImmediate(appContext)) return

        viewModelScope.launch {
            pendingSyncMutex.withLock {
                val pending = AutoTrackPreferences.readPending(appContext)
                if (pending.isEmpty()) return@withLock
                var syncedCount = 0
                pending.forEach { item ->
                    val res = repository.addExpense(
                        userId = currentUserId,
                        title = item.title,
                        amount = item.amount,
                        category = item.category,
                        note = "Авто-учёт • ${item.sourceBank}",
                        spentAtMillis = item.capturedAtMillis
                    )
                    if (res.isSuccess) {
                        AutoTrackPreferences.removePending(appContext, item.id)
                        syncedCount++
                    }
                }
                if (syncedCount > 0) {
                    _snackbarEvents.tryEmit("Синхронизировано авто-трат: $syncedCount")
                }
            }
        }
    }

    fun saveBudgetSettings(
        monthlyLimit: Double,
        savingsGoal: Double,
        currency: CurrencyOption,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.saveBudgetSettings(currentUserId, monthlyLimit, savingsGoal, currency)
            _isSaving.value = false
            result.fold(
                onSuccess = {
                    _snackbarEvents.tryEmit("Бюджет обновлён")
                    onDone()
                },
                onFailure = { err ->
                    _snackbarEvents.tryEmit(err.localizedMessage ?: "Не удалось сохранить настройки")
                }
            )
        }
    }

    fun generateAiReport() {
        val currentOverview = (overviewState.value as? UiState.Success)?.data ?: return
        val monthLabel = _selectedMonth.value.labelRu()
        aiReportJob?.cancel()
        aiReportJob = viewModelScope.launch {
            _aiReportState.value = UiState.Loading
            try {
                val report = advisorRepository.generateAiBudgetReport(
                    monthLabel = monthLabel,
                    monthExpenses = currentOverview.monthExpenses,
                    settings = currentOverview.settings
                )
                _aiReportState.value = UiState.Success(report)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiReportState.value = UiState.Error(
                    e.localizedMessage ?: "Не удалось получить разбор от ИИ. Проверьте сеть и попробуйте снова."
                )
            }
        }
    }

    fun askAiQuestion(question: String) {
        if (question.isBlank()) return
        val currentOverview = (overviewState.value as? UiState.Success)?.data ?: return
        val monthLabel = _selectedMonth.value.labelRu()
        aiChatJob?.cancel()
        aiChatJob = viewModelScope.launch {
            _aiChatState.value = UiState.Loading
            try {
                advisorRepository.askBudgetQuestionStream(
                    question = question,
                    monthLabel = monthLabel,
                    monthExpenses = currentOverview.monthExpenses,
                    settings = currentOverview.settings
                ).collect { streamedText ->
                    _aiChatState.value = UiState.Success(streamedText)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiChatState.value = UiState.Error(
                    e.localizedMessage ?: "Не удалось получить ответ. Попробуйте ещё раз."
                )
            }
        }
    }

    private companion object {
        const val TAG = "BudgetVM"
    }
}
