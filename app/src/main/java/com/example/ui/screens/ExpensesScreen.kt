package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.autotrack.CapturedTransaction
import com.example.model.BudgetSettings
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.UiState
import com.example.ui.MonthKey
import com.example.ui.components.EmptyExpensesCard
import com.example.ui.components.ExpenseRowCard
import com.example.ui.components.MonthSwitcherBar
import com.example.ui.components.PendingCapturedSection
import com.example.ui.components.dayBucketKey
import com.example.ui.components.formatCurrency
import com.example.ui.components.formatDayHeaderRu

@Composable
fun ExpensesScreen(
    expensesState: UiState<List<Expense>>,
    settings: BudgetSettings,
    selectedMonth: MonthKey,
    selectedCategoryFilter: ExpenseCategory?,
    searchQuery: String,
    pendingTransactions: List<CapturedTransaction>,
    onApprovePending: (CapturedTransaction) -> Unit,
    onDismissPending: (String) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenSettings: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectCategoryFilter: (ExpenseCategory?) -> Unit,
    onAddExpense: () -> Unit,
    onEditExpense: (Expense) -> Unit,
    onDeleteExpense: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val currency = settings.currency()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MonthSwitcherBar(
                    month = selectedMonth,
                    onPreviousMonth = onPreviousMonth,
                    onNextMonth = onNextMonth,
                    onOpenSettings = onOpenSettings
                )

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Поиск по названию или заметке...") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Очистить поиск")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expenses_search_input")
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedCategoryFilter == null,
                        onClick = { onSelectCategoryFilter(null) },
                        label = { Text("Все") },
                        modifier = Modifier.testTag("filter_all")
                    )
                    ExpenseCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategoryFilter == cat,
                            onClick = { onSelectCategoryFilter(cat) },
                            leadingIcon = {
                                Icon(
                                    imageVector = cat.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = cat.accentColor
                                )
                            },
                            label = { Text(cat.labelRu) },
                            modifier = Modifier.testTag("filter_${cat.name}")
                        )
                    }
                }
            }

            when (expensesState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is UiState.Error -> {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = expensesState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        )
                    }
                }

                is UiState.Success -> {
                    val items = expensesState.data
                    if (items.isEmpty() && pendingTransactions.isEmpty()) {
                        Box(modifier = Modifier.padding(16.dp)) {
                            if (searchQuery.isBlank() && selectedCategoryFilter == null) {
                                EmptyExpensesCard(onAddClick = onAddExpense)
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surface
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Ничего не найдено",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "Попробуйте изменить фильтр категории или поисковый запрос.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val grouped = remember(items) {
                            items.groupBy { dayBucketKey(it.spentAtMillis) }
                                .entries
                                .sortedByDescending { it.key }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (pendingTransactions.isNotEmpty()) {
                                item(key = "pending_captured_section") {
                                    PendingCapturedSection(
                                        pending = pendingTransactions,
                                        currency = currency,
                                        onApprove = onApprovePending,
                                        onDismiss = onDismissPending
                                    )
                                }
                            }
                            grouped.forEach { (dayMillis, dayItems) ->
                                val dayTotal = dayItems.sumOf { it.amount }
                                item(key = "header_$dayMillis") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp, bottom = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = formatDayHeaderRu(dayMillis),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = formatCurrency(dayTotal, currency),
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontFeatureSettings = "tnum"
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                itemsIndexed(
                                    items = dayItems,
                                    key = { index, exp -> "${exp.id.ifBlank { "exp" }}_${dayMillis}_$index" }
                                ) { _, expense ->
                                    ExpenseRowCard(
                                        expense = expense,
                                        currency = currency,
                                        onClick = { onEditExpense(expense) },
                                        onDelete = { onDeleteExpense(expense.id) }
                                    )
                                }
                            }
                            item { Spacer(modifier = Modifier.height(12.dp)) }
                        }
                    }
                }
            }
        }
    }
}
