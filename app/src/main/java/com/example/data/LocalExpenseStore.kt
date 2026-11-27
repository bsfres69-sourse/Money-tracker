package com.example.data

import android.content.Context
import com.example.model.BudgetSettings
import com.example.model.CurrencyOption
import com.example.model.Expense
import com.example.model.ExpenseCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local fallback store used automatically if the app was compiled without google-services.json
 * (e.g. standalone GitHub Release APK), preventing startup crashes and keeping all tracking offline-ready.
 */
object LocalExpenseStore {
    private const val PREFS_NAME = "kopilka_local_store"
    private const val KEY_EXPENSES = "expenses_json"
    private const val KEY_LIMIT = "monthly_limit"
    private const val KEY_GOAL = "savings_goal"
    private const val KEY_CURRENCY = "currency_code"
    private const val LOCAL_USER_ID = "local_user"

    private val _expensesFlow = MutableStateFlow<List<Expense>>(emptyList())
    private val _settingsFlow = MutableStateFlow(BudgetSettings(userId = LOCAL_USER_ID))
    @Volatile
    private var loaded = false

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (loaded) return
        val appContext = context.applicationContext
        _expensesFlow.value = readExpenses(appContext)
        _settingsFlow.value = readSettings(appContext)
        loaded = true
    }

    fun observeExpenses(context: Context): Flow<List<Expense>> {
        ensureLoaded(context)
        return _expensesFlow.asStateFlow()
    }

    fun observeBudgetSettings(context: Context): Flow<BudgetSettings?> {
        ensureLoaded(context)
        return _settingsFlow.asStateFlow()
    }

    @Synchronized
    fun addExpense(
        context: Context,
        title: String,
        amount: Double,
        category: ExpenseCategory,
        note: String?,
        spentAtMillis: Long
    ): Result<Unit> = runCatching {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        val cleanTitle = title.trim()
        require(cleanTitle.length in 1..80) { "Название должно быть от 1 до 80 символов." }
        require(amount > 0.0 && amount <= 100_000_000.0) { "Сумма должна быть больше 0." }
        require(spentAtMillis > 0L) { "Некорректная дата расхода." }

        val newItem = Expense(
            id = UUID.randomUUID().toString(),
            userId = LOCAL_USER_ID,
            title = cleanTitle,
            amount = amount,
            category = category.name,
            note = note?.trim()?.takeIf { it.isNotEmpty() }?.take(240),
            spentAtMillis = spentAtMillis
        )
        val updated = (_expensesFlow.value + newItem).sortedByDescending { it.spentAtMillis }
        persistExpenses(appContext, updated)
        _expensesFlow.value = updated
    }

    @Synchronized
    fun updateExpense(
        context: Context,
        expenseId: String,
        title: String,
        amount: Double,
        category: ExpenseCategory,
        note: String?,
        spentAtMillis: Long
    ): Result<Unit> = runCatching {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        require(expenseId.isNotBlank()) { "Некорректный ID расхода." }
        val cleanTitle = title.trim()
        require(cleanTitle.length in 1..80) { "Название должно быть от 1 до 80 символов." }
        require(amount > 0.0 && amount <= 100_000_000.0) { "Сумма должна быть больше 0." }
        require(spentAtMillis > 0L) { "Некорректная дата расхода." }

        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }?.take(240)
        val updated = _expensesFlow.value.map { item ->
            if (item.id == expenseId) {
                item.copy(
                    title = cleanTitle,
                    amount = amount,
                    category = category.name,
                    note = cleanNote,
                    spentAtMillis = spentAtMillis
                )
            } else {
                item
            }
        }.sortedByDescending { it.spentAtMillis }
        persistExpenses(appContext, updated)
        _expensesFlow.value = updated
    }

    @Synchronized
    fun deleteExpense(context: Context, expenseId: String): Result<Unit> = runCatching {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        require(expenseId.isNotBlank()) { "Некорректный ID расхода." }
        val updated = _expensesFlow.value.filterNot { it.id == expenseId }
        persistExpenses(appContext, updated)
        _expensesFlow.value = updated
    }

    @Synchronized
    fun saveBudgetSettings(
        context: Context,
        monthlyLimit: Double,
        savingsGoal: Double,
        currency: CurrencyOption
    ): Result<Unit> = runCatching {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        require(monthlyLimit > 0.0 && monthlyLimit <= 100_000_000.0) {
            "Лимит бюджета должен быть больше 0."
        }
        require(savingsGoal >= 0.0 && savingsGoal <= 100_000_000.0) {
            "Цель накоплений не может быть отрицательной."
        }

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_LIMIT, monthlyLimit.toString())
            .putString(KEY_GOAL, savingsGoal.toString())
            .putString(KEY_CURRENCY, currency.code)
            .apply()

        _settingsFlow.value = BudgetSettings(
            userId = LOCAL_USER_ID,
            monthlyLimit = monthlyLimit,
            savingsGoal = savingsGoal,
            currencyCode = currency.code
        )
    }

    private fun readExpenses(context: Context): List<Expense> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_EXPENSES, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                    val noteVal = if (obj.has("note") && !obj.isNull("note")) obj.optString("note") else null
                    add(
                        Expense(
                            id = id,
                            userId = LOCAL_USER_ID,
                            title = obj.optString("title", "Трата"),
                            amount = obj.optDouble("amount", 0.0),
                            category = obj.optString("category", ExpenseCategory.OTHER.name),
                            note = noteVal?.takeIf { it.isNotBlank() },
                            spentAtMillis = obj.optLong("spentAtMillis", System.currentTimeMillis())
                        )
                    )
                }
            }.sortedByDescending { it.spentAtMillis }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistExpenses(context: Context, list: List<Expense>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("amount", item.amount)
                    put("category", item.category)
                    if (item.note != null) put("note", item.note)
                    put("spentAtMillis", item.spentAtMillis)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_EXPENSES, arr.toString())
            .apply()
    }

    private fun readSettings(context: Context): BudgetSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val limit = prefs.getString(KEY_LIMIT, null)?.toDoubleOrNull() ?: 45000.0
        val goal = prefs.getString(KEY_GOAL, null)?.toDoubleOrNull() ?: 10000.0
        val currencyCode = prefs.getString(KEY_CURRENCY, null) ?: CurrencyOption.RUB.code
        return BudgetSettings(
            userId = LOCAL_USER_ID,
            monthlyLimit = limit,
            savingsGoal = goal,
            currencyCode = currencyCode
        )
    }
}
