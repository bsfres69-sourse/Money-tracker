package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.autotrack.CapturedTransaction
import com.example.model.CurrencyOption
import com.example.model.Expense
import com.example.model.UiState
import com.example.ui.BudgetOverviewSummary
import com.example.ui.MonthKey
import com.example.ui.components.AutoTrackStatusCard
import com.example.ui.components.CategoryDonutChart
import com.example.ui.components.EmptyExpensesCard
import com.example.ui.components.ExpenseRowCard
import com.example.ui.components.HeroBudgetCard
import com.example.ui.components.MonthSwitcherBar
import com.example.ui.components.PendingCapturedSection
import com.example.ui.components.formatCurrency
import kotlin.math.roundToInt

@Composable
fun OverviewScreen(
    overviewState: UiState<BudgetOverviewSummary>,
    selectedMonth: MonthKey,
    hasNotificationAccess: Boolean,
    isAutoTrackEnabled: Boolean,
    lastCapturedSummary: String?,
    pendingTransactions: List<CapturedTransaction>,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSystemNotificationSettings: () -> Unit,
    onOpenAutoTrackSettings: () -> Unit,
    onApprovePending: (CapturedTransaction) -> Unit,
    onDismissPending: (String) -> Unit,
    onAddExpense: () -> Unit,
    onEditExpense: (Expense) -> Unit,
    onSeeAllExpenses: () -> Unit,
    onOpenAdvice: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                MonthSwitcherBar(
                    month = selectedMonth,
                    onPreviousMonth = onPreviousMonth,
                    onNextMonth = onNextMonth,
                    onOpenSettings = onOpenSettings
                )
            }

            when (overviewState) {
                is UiState.Loading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }

                is UiState.Error -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = overviewState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            )
                        }
                    }
                }

                is UiState.Success -> {
                    val summary = overviewState.data
                    val currency = summary.settings.currency()

                    item {
                        HeroBudgetCard(
                            summary = summary,
                            onEditBudget = onOpenSettings
                        )
                    }

                    item {
                        AutoTrackStatusCard(
                            hasNotificationAccess = hasNotificationAccess,
                            isAutoTrackEnabled = isAutoTrackEnabled,
                            lastCapturedSummary = lastCapturedSummary,
                            onOpenSystemNotificationSettings = onOpenSystemNotificationSettings,
                            onOpenAutoTrackSettings = onOpenAutoTrackSettings
                        )
                    }

                    if (pendingTransactions.isNotEmpty()) {
                        item {
                            PendingCapturedSection(
                                pending = pendingTransactions,
                                currency = currency,
                                onApprove = onApprovePending,
                                onDismiss = onDismissPending
                            )
                        }
                    }

                    // Quick Instant Advice Teaser
                    val topInsight = summary.instantInsights.firstOrNull()
                    if (topInsight != null) {
                        item {
                            Surface(
                                onClick = onOpenAdvice,
                                shape = RoundedCornerShape(20.dp),
                                color = if (topInsight.isWarning) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("overview_advice_teaser")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (topInsight.isWarning) MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                                                else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (topInsight.isWarning) Icons.Rounded.WarningAmber else Icons.Rounded.Lightbulb,
                                            contentDescription = null,
                                            tint = if (topInsight.isWarning) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = topInsight.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = topInsight.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = "Перейти к советам",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    if (summary.monthExpenses.isEmpty()) {
                        item {
                            EmptyExpensesCard(onAddClick = onAddExpense)
                        }
                    } else {
                        // Category Breakdown Donut Card
                        item {
                            Card(
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "По категориям",
                                            style = MaterialTheme.typography.titleLarge
                                        )
                                        TextButton(onClick = onOpenAdvice) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoAwesome,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Советы ИИ")
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                                    ) {
                                        CategoryDonutChart(
                                            slices = summary.categorySlices,
                                            centerLabel = "${summary.monthExpenses.size} трат",
                                            centerValue = formatCurrency(
                                                summary.totalSpent,
                                                currency,
                                                showDecimalsIfNonZero = false
                                            ),
                                            chartSize = 148.dp,
                                            strokeWidth = 18.dp
                                        )

                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            summary.categorySlices.take(5).forEach { slice ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(10.dp)
                                                                .clip(CircleShape)
                                                                .background(slice.category.accentColor)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = slice.category.labelRu,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1
                                                        )
                                                    }
                                                    Text(
                                                        text = "${(slice.shareFraction * 100).roundToInt()}%",
                                                        style = MaterialTheme.typography.labelMedium.copy(
                                                            fontWeight = FontWeight.SemiBold,
                                                            fontFeatureSettings = "tnum"
                                                        ),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Recent Expenses Header
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Последние траты",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                TextButton(
                                    onClick = onSeeAllExpenses,
                                    modifier = Modifier.testTag("see_all_expenses_button")
                                ) {
                                    Text("Все (${summary.monthExpenses.size})")
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        itemsIndexed(
                            items = summary.monthExpenses.take(4),
                            key = { index, exp -> "${exp.id.ifBlank { "exp" }}_$index" }
                        ) { _, expense ->
                            ExpenseRowCard(
                                expense = expense,
                                currency = currency,
                                onClick = { onEditExpense(expense) }
                            )
                        }
                    }
                }
            }
        }
    }
}
