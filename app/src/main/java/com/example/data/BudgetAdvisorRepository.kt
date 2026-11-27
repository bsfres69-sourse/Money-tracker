package com.example.data

import android.util.Log
import com.example.model.AdvicePriority
import com.example.model.AiBudgetReport
import com.example.model.AiTip
import com.example.model.BudgetSettings
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.InstantInsight
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.roundToInt

private const val TAG = "BudgetAdvisorRepo"

class BudgetAdvisorRepository {

    private fun ensureFirebaseAiAvailable() {
        val initialized = runCatching { FirebaseApp.getInstance() }.isSuccess
        if (!initialized) {
            throw IllegalStateException(
                "Облачный ИИ-советник недоступен в сборке без Firebase (google-services.json). Локальный расчёт бюджета выше работает полностью."
            )
        }
    }

    private val adviceSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(
                description = "Краткий доброжелательный вывод по расходам за месяц на русском языке (2-3 предложения)"
            ),
            "potentialMonthlySavings" to Schema.double(
                description = "Реалистичная сумма экономии в месяц в валюте пользователя"
            ),
            "tips" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "title" to Schema.string(description = "Короткий заголовок совета до 6 слов"),
                        "description" to Schema.string(description = "Конкретное практическое действие с цифрами на русском"),
                        "estimatedMonthlySavings" to Schema.double(description = "Ожидаемая экономия в месяц"),
                        "priority" to Schema.enumeration(
                            values = listOf("HIGH", "QUICK_WIN", "HABIT"),
                            description = "Приоритет совета"
                        )
                    )
                ),
                description = "3-4 персональных совета по экономии бюджета"
            )
        )
    )

    private val structuredModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = adviceSchema
            }
        )
    }

    private val conversationalModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash"
        )
    }

    fun buildInstantInsights(
        monthExpenses: List<Expense>,
        settings: BudgetSettings,
        selectedYear: Int,
        selectedMonthZeroBased: Int
    ): List<InstantInsight> {
        val symbol = settings.currency().symbol
        if (monthExpenses.isEmpty()) {
            return listOf(
                InstantInsight(
                    title = "Добавьте первые траты",
                    description = "Как только появятся записи за этот месяц, здесь автоматически рассчитаются темп трат, прогноз и зоны экономии."
                )
            )
        }

        val insights = mutableListOf<InstantInsight>()
        val totalSpent = monthExpenses.sumOf { it.amount }
        val limit = settings.monthlyLimit.coerceAtLeast(1.0)
        val usagePercent = ((totalSpent / limit) * 100.0).roundToInt()

        val cal = Calendar.getInstance()
        val isCurrentMonth = cal.get(Calendar.YEAR) == selectedYear &&
            cal.get(Calendar.MONTH) == selectedMonthZeroBased
        val daysInMonth = Calendar.getInstance().apply {
            set(Calendar.YEAR, selectedYear)
            set(Calendar.MONTH, selectedMonthZeroBased)
            set(Calendar.DAY_OF_MONTH, 1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH)

        if (isCurrentMonth) {
            val currentDay = cal.get(Calendar.DAY_OF_MONTH).coerceAtLeast(1)
            val daysLeft = (daysInMonth - currentDay + 1).coerceAtLeast(1)
            val dailyAvg = totalSpent / currentDay
            val projected = dailyAvg * daysInMonth
            val remaining = (limit - totalSpent).coerceAtLeast(0.0)
            val safeDaily = remaining / daysLeft

            if (projected > limit * 1.05) {
                insights += InstantInsight(
                    title = "Прогноз превышает лимит",
                    description = "При текущем темпе (~${dailyAvg.roundToInt()} $symbol/день) траты к концу месяца достигнут ${projected.roundToInt()} $symbol. Безопасный дневной лимит — ${safeDaily.roundToInt()} $symbol.",
                    isWarning = true
                )
            } else {
                insights += InstantInsight(
                    title = "Комфортный темп расходов",
                    description = "Использовано $usagePercent% бюджета. До конца месяца можно тратить до ${safeDaily.roundToInt()} $symbol в день без выхода за лимит.",
                    isWarning = false
                )
            }
        } else {
            val diff = limit - totalSpent
            insights += if (diff >= 0) {
                InstantInsight(
                    title = "Бюджет соблюдён",
                    description = "Вы уложились в лимит и сэкономили ${diff.roundToInt()} $symbol от планового бюджета.",
                    isWarning = false
                )
            } else {
                InstantInsight(
                    title = "Перерасход ${(-diff).roundToInt()} $symbol",
                    description = "В этом месяце расходы превысили установленный лимит на ${usagePercent - 100}%.",
                    isWarning = true
                )
            }
        }

        // Top category analysis
        val byCategory = monthExpenses.groupBy { it.categoryEnum() }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries
            .sortedByDescending { it.value }

        val topCategory = byCategory.firstOrNull()
        if (topCategory != null && totalSpent > 0.0) {
            val share = ((topCategory.value / totalSpent) * 100.0).roundToInt()
            val recommended = topCategory.key.recommendedSharePercent
            if (share > recommended + 10) {
                val trimTarget = (topCategory.value * 0.15).roundToInt()
                insights += InstantInsight(
                    title = "Высокая доля: ${topCategory.key.labelRu}",
                    description = "На категорию уходит $share% всех трат (рекомендуемый ориентир ~${recommended}%). Сокращение на 15% освободит около $trimTarget $symbol.",
                    isWarning = true
                )
            } else {
                insights += InstantInsight(
                    title = "Главная категория: ${topCategory.key.labelRu}",
                    description = "Составляет $share% ваших трат (${topCategory.value.roundToInt()} $symbol). Распределение выглядит сбалансированным.",
                    isWarning = false
                )
            }
        }

        // Small frequent impulse purchases check (<= 500 equivalent)
        val smallPurchases = monthExpenses.filter { it.amount <= limit * 0.02 }
        if (smallPurchases.size >= 4) {
            val smallSum = smallPurchases.sumOf { it.amount }.roundToInt()
            insights += InstantInsight(
                title = "Эффект мелких трат (${smallPurchases.size} покупок)",
                description = "Небольшие регулярные покупки суммарно составили $smallSum $symbol. Часть из них легко перенести в накопления.",
                isWarning = false
            )
        }

        return insights
    }

    suspend fun generateAiBudgetReport(
        monthLabel: String,
        monthExpenses: List<Expense>,
        settings: BudgetSettings
    ): AiBudgetReport {
        ensureFirebaseAiAvailable()
        val symbol = settings.currency().symbol
        val totalSpent = monthExpenses.sumOf { it.amount }
        val categorySummary = monthExpenses.groupBy { it.categoryEnum() }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries
            .sortedByDescending { it.value }
            .joinToString("\n") { (cat, sum) ->
                "- ${cat.labelRu}: ${sum.roundToInt()} $symbol (${monthExpenses.count { it.categoryEnum() == cat }} операций)"
            }
        val topTransactions = monthExpenses.sortedByDescending { it.amount }
            .take(8)
            .joinToString("\n") { exp ->
                "- ${exp.title} (${exp.categoryEnum().labelRu}): ${exp.amount.roundToInt()} $symbol"
            }

        val prompt = """
            Ты — внимательный и практичный финансовый консультант. Отвечай строго на русском языке.
            Период: $monthLabel
            Месячный лимит бюджета: ${settings.monthlyLimit.roundToInt()} $symbol
            Цель ежемесячных накоплений: ${settings.savingsGoal.roundToInt()} $symbol
            Потрачено всего: ${totalSpent.roundToInt()} $symbol
            Количество операций: ${monthExpenses.size}

            Расходы по категориям:
            ${categorySummary.ifBlank { "Нет расходов" }}

            Крупнейшие траты:
            ${topTransactions.ifBlank { "Нет операций" }}

            Проанализируй структуру трат и предложи 3-4 конкретных, реалистичных совета по экономии бюджета без жёстких ограничений. Указывай реальные суммы в $symbol.
        """.trimIndent()

        try {
            val response = withTimeout(60_000L) {
                structuredModel.generateContent(prompt)
            }
            val rawJson = response.text
                ?: throw IllegalStateException("Модель вернула пустой ответ.")
            val json = JSONObject(rawJson)
            val summary = json.optString("summary", "").ifBlank {
                "Персональный разбор бюджета готов."
            }
            val potential = json.optDouble("potentialMonthlySavings", 0.0).coerceAtLeast(0.0)
            val tipsArray = json.optJSONArray("tips")
            val tips = buildList {
                if (tipsArray != null) {
                    for (i in 0 until tipsArray.length()) {
                        val obj = tipsArray.getJSONObject(i)
                        val priorityRaw = obj.optString("priority", "HABIT")
                        val priority = AdvicePriority.entries.firstOrNull { it.name == priorityRaw }
                            ?: AdvicePriority.HABIT
                        add(
                            AiTip(
                                title = obj.optString("title", "Совет по бюджету"),
                                description = obj.optString("description", ""),
                                estimatedMonthlySavings = obj.optDouble("estimatedMonthlySavings", 0.0)
                                    .coerceAtLeast(0.0),
                                priority = priority
                            )
                        )
                    }
                }
            }
            return AiBudgetReport(
                summary = summary,
                potentialMonthlySavings = potential,
                tips = tips
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI budget report timed out", e)
            throw IllegalStateException("Превышено время ожидания ответа (60 сек). Попробуйте ещё раз.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate AI budget report", e)
            throw e
        }
    }

    fun askBudgetQuestionStream(
        question: String,
        monthLabel: String,
        monthExpenses: List<Expense>,
        settings: BudgetSettings
    ): Flow<String> = flow {
        ensureFirebaseAiAvailable()
        val symbol = settings.currency().symbol
        val totalSpent = monthExpenses.sumOf { it.amount }
        val breakdown = monthExpenses.groupBy { it.categoryEnum() }
            .entries
            .sortedByDescending { it.value.sumOf { e -> e.amount } }
            .joinToString(", ") { (cat, list) ->
                "${cat.labelRu}: ${list.sumOf { it.amount }.roundToInt()} $symbol"
            }

        val prompt = """
            Ты — дружелюбный финансовый помощник в приложении «Копилка». Отвечай кратко, по делу и на русском языке (без лишней воды, списком или 2-3 абзацами).
            Контекст пользователя за $monthLabel:
            - Лимит: ${settings.monthlyLimit.roundToInt()} $symbol
            - Цель накоплений: ${settings.savingsGoal.roundToInt()} $symbol
            - Потрачено: ${totalSpent.roundToInt()} $symbol
            - Категории: ${breakdown.ifBlank { "пока нет трат" }}

            Вопрос пользователя: ${question.trim()}
        """.trimIndent()

        val accumulated = StringBuilder()
        try {
            withTimeout(60_000L) {
                conversationalModel.generateContentStream(prompt).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        emit(accumulated.toString())
                    }
                }
            }
            if (accumulated.isBlank()) {
                throw IllegalStateException("Модель вернула пустой ответ.")
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI question stream timed out", e)
            throw IllegalStateException("Ответ занял больше 60 секунд. Попробуйте уточнить вопрос.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI question stream failed", e)
            throw e
        }
    }
}
