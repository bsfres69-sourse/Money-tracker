package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.autotrack.BankNotificationParser
import com.example.autotrack.ParsedBankTransaction
import com.example.model.BudgetSettings
import com.example.model.CurrencyOption
import com.example.model.Expense
import com.example.model.ExpenseCategory
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditExpenseSheet(
    editingExpense: Expense?,
    prefilledTransaction: ParsedBankTransaction? = null,
    currency: CurrencyOption,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (title: String, amount: Double, category: ExpenseCategory, note: String?, spentAtMillis: Long) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember(editingExpense, prefilledTransaction) {
        mutableStateOf(editingExpense?.title ?: prefilledTransaction?.title.orEmpty())
    }
    var amountText by remember(editingExpense, prefilledTransaction) {
        val initialAmt = editingExpense?.amount ?: prefilledTransaction?.amount
        mutableStateOf(
            initialAmt?.let {
                if (it % 1.0 == 0.0) it.toLong().toString() else it.toString()
            }.orEmpty()
        )
    }
    var selectedCategory by remember(editingExpense, prefilledTransaction) {
        mutableStateOf(
            editingExpense?.categoryEnum()
                ?: prefilledTransaction?.category
                ?: ExpenseCategory.FOOD
        )
    }
    var note by remember(editingExpense, prefilledTransaction) {
        mutableStateOf(
            editingExpense?.note
                ?: prefilledTransaction?.let { "Из сообщения • ${it.sourceBank}" }.orEmpty()
        )
    }
    var spentAtMillis by remember(editingExpense, prefilledTransaction) {
        mutableLongStateOf(editingExpense?.spentAtMillis ?: System.currentTimeMillis())
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var showPasteParser by remember { mutableStateOf(false) }
    var rawBankText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (editingExpense == null) "Новая трата" else "Редактировать трату",
                    style = MaterialTheme.typography.headlineSmall
                )
                if (editingExpense != null && onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.testTag("sheet_delete_expense_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Удалить")
                    }
                } else if (editingExpense == null) {
                    TextButton(
                        onClick = { showPasteParser = !showPasteParser },
                        modifier = Modifier.testTag("toggle_paste_sms_button")
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Из СМС / пуша")
                    }
                }
            }

            if (showPasteParser) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = rawBankText,
                            onValueChange = { rawBankText = it },
                            label = { Text("Вставьте текст СМС или уведомления банка") },
                            placeholder = { Text("Например: Покупка 450 ₽ Пятёрочка") },
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                val parsed = BankNotificationParser.parse("", null, rawBankText)
                                if (parsed != null) {
                                    title = parsed.title
                                    amountText = if (parsed.amount % 1.0 == 0.0) {
                                        parsed.amount.toLong().toString()
                                    } else {
                                        parsed.amount.toString()
                                    }
                                    selectedCategory = parsed.category
                                    showPasteParser = false
                                    validationError = null
                                } else {
                                    validationError = "Не удалось распознать сумму списания. Проверьте текст."
                                }
                            },
                            enabled = rawBankText.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Распознать и заполнить")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = amountText,
                onValueChange = { input ->
                    val filtered = input.replace(',', '.').filter { it.isDigit() || it == '.' }
                    if (filtered.count { it == '.' } <= 1) {
                        amountText = filtered
                        validationError = null
                    }
                },
                label = { Text("Сумма (${currency.symbol})") },
                placeholder = { Text("Например, 450") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_amount_input")
            )

            // Quick amount add chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(100, 300, 500, 1000).forEach { addVal ->
                    Surface(
                        onClick = {
                            val current = amountText.toDoubleOrNull() ?: 0.0
                            val next = (current + addVal).coerceAtMost(100_000_000.0)
                            amountText = if (next % 1.0 == 0.0) next.roundToLong().toString() else next.toString()
                            validationError = null
                        },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = "+$addVal",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = {
                    if (it.length <= 80) {
                        title = it
                        validationError = null
                    }
                },
                label = { Text("На что потратили") },
                placeholder = { Text("Кофе, супермаркет, такси...") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_title_input")
            )

            Text(
                text = "Категория",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExpenseCategory.entries.forEach { category ->
                    val isSelected = selectedCategory == category
                    Surface(
                        onClick = { selectedCategory = category },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            category.accentColor.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) category.accentColor else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("category_chip_${category.name}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(category.accentColor.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = category.icon,
                                    contentDescription = null,
                                    tint = category.accentColor,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = category.labelRu,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Date quick chips + picker trigger
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = formatShortDateRu(spentAtMillis) == "Сегодня",
                    onClick = { spentAtMillis = System.currentTimeMillis() },
                    label = { Text("Сегодня") }
                )
                FilterChip(
                    selected = formatShortDateRu(spentAtMillis) == "Вчера",
                    onClick = {
                        spentAtMillis = Calendar.getInstance().apply {
                            add(Calendar.DAY_OF_YEAR, -1)
                        }.timeInMillis
                    },
                    label = { Text("Вчера") }
                )
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(formatShortDateRu(spentAtMillis), maxLines = 1)
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { if (it.length <= 240) note = it },
                label = { Text("Заметка (необязательно)") },
                placeholder = { Text("Комментарий для анализа") },
                maxLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_note_input")
            )

            if (validationError != null) {
                Text(
                    text = validationError!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Button(
                onClick = {
                    val parsedAmount = amountText.toDoubleOrNull()
                    when {
                        parsedAmount == null || parsedAmount <= 0.0 || parsedAmount > 100_000_000.0 -> {
                            validationError = "Введите корректную сумму больше 0"
                        }
                        title.trim().isEmpty() -> {
                            // Auto-fill category name if user wants super quick entry, or validate cleanly
                            validationError = "Укажите короткое название расхода"
                        }
                        else -> {
                            onSave(title.trim(), parsedAmount, selectedCategory, note.trim().ifEmpty { null }, spentAtMillis)
                        }
                    }
                },
                enabled = !isSaving,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("save_expense_button")
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isSaving) "Сохраняем..." else "Сохранить")
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = spentAtMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { utcPicked ->
                            val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = utcPicked
                            }
                            val localCal = Calendar.getInstance().apply {
                                set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                                set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                                set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                                set(Calendar.HOUR_OF_DAY, 12)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            spentAtMillis = localCal.timeInMillis
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Выбрать")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Отмена")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BudgetSettingsDialog(
    currentSettings: BudgetSettings,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (monthlyLimit: Double, savingsGoal: Double, currency: CurrencyOption) -> Unit
) {
    var limitText by remember(currentSettings) {
        mutableStateOf(currentSettings.monthlyLimit.roundToLong().toString())
    }
    var goalText by remember(currentSettings) {
        mutableStateOf(currentSettings.savingsGoal.roundToLong().toString())
    }
    var selectedCurrency by remember(currentSettings) {
        mutableStateOf(currentSettings.currency())
    }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Настройки бюджета",
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = limitText,
                    onValueChange = { input ->
                        val filtered = input.filter { it.isDigit() }
                        limitText = filtered
                        errorText = null
                    },
                    label = { Text("Лимит расходов в месяц (${selectedCurrency.symbol})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monthly_limit_input")
                )

                OutlinedTextField(
                    value = goalText,
                    onValueChange = { input ->
                        val filtered = input.filter { it.isDigit() }
                        goalText = filtered
                        errorText = null
                    },
                    label = { Text("Цель накоплений в месяц (${selectedCurrency.symbol})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("savings_goal_input")
                )

                Text(
                    text = "Валюта",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CurrencyOption.entries.forEach { option ->
                        FilterChip(
                            selected = selectedCurrency == option,
                            onClick = { selectedCurrency = option },
                            label = { Text(option.labelRu) },
                            modifier = Modifier.testTag("currency_chip_${option.code}")
                        )
                    }
                }

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val limit = limitText.toDoubleOrNull()
                    val goal = goalText.toDoubleOrNull() ?: 0.0
                    when {
                        limit == null || limit <= 0.0 || limit > 100_000_000.0 -> {
                            errorText = "Укажите лимит больше 0"
                        }
                        goal < 0.0 || goal > 100_000_000.0 -> {
                            errorText = "Некорректная цель накоплений"
                        }
                        else -> onSave(limit, goal, selectedCurrency)
                    }
                },
                enabled = !isSaving,
                modifier = Modifier.testTag("save_budget_settings_button")
            ) {
                Text(if (isSaving) "Сохраняем..." else "Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
