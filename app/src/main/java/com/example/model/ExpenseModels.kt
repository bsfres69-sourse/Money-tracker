package com.example.model

import androidx.annotation.Keep
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class ExpenseCategory(
    val labelRu: String,
    val icon: ImageVector,
    val accentColor: Color,
    val recommendedSharePercent: Int
) {
    FOOD("Еда и кафе", Icons.Rounded.Restaurant, Color(0xFF0D7A64), 30),
    TRANSPORT("Транспорт", Icons.Rounded.DirectionsCar, Color(0xFF2D6EA8), 15),
    HOME("Дом и ЖКХ", Icons.Rounded.Home, Color(0xFF7B5EA7), 25),
    ENTERTAINMENT("Досуг", Icons.Rounded.Movie, Color(0xFFD9822B), 10),
    HEALTH("Здоровье", Icons.Rounded.Favorite, Color(0xFFC84B31), 8),
    SHOPPING("Покупки", Icons.Rounded.ShoppingBag, Color(0xFFB85D8E), 12),
    SUBSCRIPTIONS("Подписки", Icons.Rounded.Autorenew, Color(0xFF3E8E7E), 5),
    OTHER("Другое", Icons.Rounded.AccountBalanceWallet, Color(0xFF6B7773), 10);

    companion object {
        fun fromRaw(raw: String?): ExpenseCategory =
            entries.firstOrNull { it.name == raw } ?: OTHER
    }
}

enum class CurrencyOption(val code: String, val symbol: String, val labelRu: String) {
    RUB("RUB", "₽", "Рубль (₽)"),
    USD("USD", "$", "Доллар ($)"),
    EUR("EUR", "€", "Евро (€)"),
    KZT("KZT", "₸", "Тенге (₸)"),
    BYN("BYN", "Br", "Бел. рубль (Br)");

    companion object {
        fun fromCode(code: String?): CurrencyOption =
            entries.firstOrNull { it.code == code } ?: RUB
    }
}

@Keep
@IgnoreExtraProperties
data class Expense(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val amount: Double = 0.0,
    val category: String = ExpenseCategory.FOOD.name,
    val note: String? = null,
    val spentAtMillis: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun categoryEnum(): ExpenseCategory = ExpenseCategory.fromRaw(category)

    companion object {
        fun toCreateMap(
            userId: String,
            title: String,
            amount: Double,
            category: ExpenseCategory,
            note: String?,
            spentAtMillis: Long
        ): Map<String, Any> {
            val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }?.take(240)
            return buildMap {
                put("userId", userId)
                put("title", title.trim().take(80))
                put("amount", amount)
                put("category", category.name)
                if (cleanNote != null) {
                    put("note", cleanNote)
                }
                put("spentAtMillis", spentAtMillis)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
        }
    }
}

@Keep
@IgnoreExtraProperties
data class BudgetSettings(
    val userId: String = "",
    val monthlyLimit: Double = 45000.0,
    val savingsGoal: Double = 10000.0,
    val currencyCode: String = CurrencyOption.RUB.code,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun currency(): CurrencyOption = CurrencyOption.fromCode(currencyCode)
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class InstantInsight(
    val title: String,
    val description: String,
    val isWarning: Boolean = false
)

enum class AdvicePriority(val labelRu: String) {
    HIGH("Высокий эффект"),
    QUICK_WIN("Быстрая экономия"),
    HABIT("Привычка")
}

data class AiTip(
    val title: String,
    val description: String,
    val estimatedMonthlySavings: Double,
    val priority: AdvicePriority
)

data class AiBudgetReport(
    val summary: String,
    val potentialMonthlySavings: Double,
    val tips: List<AiTip>
)
