package com.example.autotrack

import com.example.model.ExpenseCategory

data class ParsedBankTransaction(
    val title: String,
    val amount: Double,
    val category: ExpenseCategory,
    val sourceBank: String,
    val rawSnippet: String
)

object BankNotificationParser {

    private val knownBanks = mapOf(
        "ru.sberbankmobile" to "СберБанк",
        "com.idamob.tinkoff.android" to "Т-Банк",
        "com.tinkoff.sme" to "Т-Банк",
        "ru.alfabank.mobile.android" to "Альфа-Банк",
        "ru.vtb24.mobilebanking.android" to "ВТБ",
        "ru.ozon.fintech.finance" to "Ozon Банк",
        "com.yandex.bank" to "Яндекс Пэй",
        "ru.raiffeisennews" to "Райффайзен",
        "ru.gazprombank.android.mobilebank.app" to "Газпромбанк",
        "ru.mts.mymts" to "МТС Банк",
        "ru.mtsbank.mobile" to "МТС Банк",
        "ru.sovcombank.halva.v1" to "Халва",
        "ru.nspk.mirpay" to "Mir Pay",
        "com.google.android.apps.walletnfcrel" to "Google Wallet",
        "com.revolut.revolut" to "Revolut"
    )

    private val otpOrSpamKeywords = listOf(
        "код подтверждения", "одноразовый пароль", "никому не сообщайте",
        "никому не говорите", "пароль для входа", "код для входа",
        "введите код", "одобрен кредит", "кэшбэк до", "скидка до",
        "промокод", "акция", "% годовых", "verification code", "one-time password"
    )

    private val incomeKeywords = listOf(
        "пополнение", "зачисление", "поступление", "возврат средств",
        "возврат покупки", "зарплата", "перевод вам", "получен перевод",
        "приход ", "credited", "deposited", "refund", "cashback"
    )

    private val spendingKeywords = listOf(
        "покупка", "оплата", "списание", "платёж", "платеж", "списано",
        "перевод", "чек на", "оплачено", "потрачено", "выдача наличных",
        "spent", "paid", "purchase", "payment", "debited", "charged"
    )

    private val balanceCutRegex = Regex(
        """(?iu)(?:^|[\s.,:;])(?:доступно|баланс|остаток|счёт|счет|balance|available).*$"""
    )

    // Matches numbers like "1 250,50 ₽", "450р", "890.00 RUB", "$14.99", "25 EUR", "1200 ₸"
    private val amountWithCurrencyRegex = Regex(
        """(?i)(?:(\$|€)\s*([0-9][0-9\s\u00A0]*?(?:[.,][0-9]{1,2})?))|(?:([0-9][0-9\s\u00A0]*?(?:[.,][0-9]{1,2})?)\s*(₽|руб\.?|rur|rub|\$|usd|€|eur|₸|kzt|byn|р\.?(?![а-яa-z])))"""
    )

    private val cardMaskRegex = Regex("""(?i)(?:\*\d{4}|мир\s*\d{4}|visa\s*\d{4}|mc\s*\d{4}|карт[аые]\s*\*?\d{4}|счёт\s*\*?\d{4})""")

    fun resolveBankName(packageName: String, title: String?): String {
        knownBanks[packageName]?.let { return it }
        knownBanks.entries.firstOrNull { packageName.startsWith(it.key) }?.let { return it.value }
        val cleanTitle = title?.trim().orEmpty()
        if (cleanTitle.isNotEmpty() && cleanTitle.length <= 28) return cleanTitle
        return "Банк"
    }

    fun isKnownBankPackage(packageName: String): Boolean =
        knownBanks.keys.any { packageName == it || packageName.startsWith(it) }

    fun parse(
        packageName: String,
        notificationTitle: String?,
        notificationText: String?
    ): ParsedBankTransaction? {
        val combined = listOfNotNull(notificationTitle?.trim(), notificationText?.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (combined.length < 4) return null

        val lower = combined.lowercase()
        if (otpOrSpamKeywords.any { lower.contains(it) }) return null
        if (incomeKeywords.any { lower.contains(it) }) return null

        val isKnownBank = isKnownBankPackage(packageName)
        val hasSpendingCue = spendingKeywords.any { lower.contains(it) }
        if (!isKnownBank && !hasSpendingCue) return null

        val textBeforeBalance = balanceCutRegex.replace(notificationText ?: combined, "").trim()
        val searchTarget = if (textBeforeBalance.isNotEmpty()) textBeforeBalance else combined

        val match = amountWithCurrencyRegex.find(searchTarget)
            ?: amountWithCurrencyRegex.find(combined)
            ?: return null

        val rawNum = (match.groupValues[2].ifEmpty { match.groupValues[3] })
            .replace("\u00A0", "")
            .replace(" ", "")
            .replace(',', '.')

        val amount = rawNum.toDoubleOrNull() ?: return null
        if (amount <= 0.0 || amount > 100_000_000.0) return null

        // If from a known bank without explicit spending cue, still require we didn't match an income or generic promo
        if (!hasSpendingCue && !isKnownBank) return null

        val sourceBank = resolveBankName(packageName, notificationTitle)
        val merchantTitle = extractMerchantTitle(
            rawText = searchTarget,
            amountMatch = match.value,
            sourceBank = sourceBank
        )
        val category = detectCategory("$merchantTitle $lower")

        return ParsedBankTransaction(
            title = merchantTitle,
            amount = amount,
            category = category,
            sourceBank = sourceBank,
            rawSnippet = combined.take(160)
        )
    }

    private fun extractMerchantTitle(
        rawText: String,
        amountMatch: String,
        sourceBank: String
    ): String {
        var cleaned = rawText
            .replace(amountMatch, " ")
            .let { cardMaskRegex.replace(it, " ") }

        // Remove common spending prefix words and filler prepositions
        val removeWords = listOf(
            "покупка", "оплата", "списание", "платёж", "платеж", "списано",
            "оплачено", "потрачено", "на сумму", "сумма", "purchase", "payment",
            "spent", "paid", "debited", "charged", "успешно", "выполнено"
        )
        removeWords.forEach { word ->
            cleaned = cleaned.replace(
                Regex("""(?iu)(?:^|(?<=[\s.,:;—\-]))$word(?=$|[\s.,:;—\-])"""),
                " "
            )
        }

        cleaned = cleaned
            .replace(Regex("""^[.,:;—\-\s]+"""), "")
            .replace(Regex("""[.,:;—\-\s]+$"""), "")
            .replace(Regex("""^(?iu)(?:в|at|in|на)\s+"""), "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()

        return if (cleaned.length >= 2) {
            cleaned.take(60)
        } else {
            "Покупка ($sourceBank)".take(60)
        }
    }

    fun detectCategory(text: String): ExpenseCategory {
        val lower = text.lowercase()
        return when {
            listOf(
                "пятёрочка", "пятерочка", "магнит", "перекрёсток", "перекресток",
                "вкусвилл", "лента", "ашан", "дикси", "самокат", "лавка",
                "яндекс еда", "yandex.eda", "delivery", "кофе", "coffee", "кафе",
                "cafe", "ресторан", "бургер", "пицца", "kfc", "вкусно", "шаурма",
                "пекарня", "столовая", "продукты", "supermarket", "grocery", "starbucks"
            ).any { lower.contains(it) } -> ExpenseCategory.FOOD

            listOf(
                "такси", "taxi", "яндекс go", "yandex.go", "uber", "метро",
                "тройка", "подорожник", "ржд", "аэрофлот", "победа", "азс",
                "лукойл", "газпромнефть", "роснефть", "татнефть", "парковка",
                "каршеринг", "делимобиль", "транспорт", "билет", "автобус"
            ).any { lower.contains(it) } -> ExpenseCategory.TRANSPORT

            listOf(
                "яндекс плюс", "yandex plus", "spotify", "netflix", "youtube",
                "apple", "google play", "кинопоиск", "okko", "ivi", "telegram",
                "подписка", "icloud", "chatgpt", "openai", "мтс", "билайн",
                "мегафон", "tele2", "интернет", "связь", "ростелеком"
            ).any { lower.contains(it) } -> ExpenseCategory.SUBSCRIPTIONS

            listOf(
                "аптека", "здравсити", "еаптека", "ригла", "36.6", "клиника",
                "медси", "инвитро", "гемотест", "стоматолог", "врач", "больница",
                "pharmacy", "clinic", "анализ"
            ).any { lower.contains(it) } -> ExpenseCategory.HEALTH

            listOf(
                "ozon", "озон", "wildberries", "яндекс маркет", "авито", "dns",
                "м.видео", "эльдорадо", "спортмастер", "золотое яблоко", "летуаль",
                "lamoda", "одежда", "обувь", "магазин", "маркет"
            ).any { lower.contains(it) } -> ExpenseCategory.SHOPPING

            listOf(
                "жкх", "квартплата", "мосэнерго", "водоканал", "тсж", "леруа",
                "лемана", "hoff", "ремонт", "коммунал", "электроэнерг"
            ).any { lower.contains(it) } -> ExpenseCategory.HOME

            listOf(
                "кино", "театр", "концерт", "музей", "кассир", "афиша",
                "steam", "playstation", "боулинг", "бильярд", "бар "
            ).any { lower.contains(it) } -> ExpenseCategory.ENTERTAINMENT

            else -> ExpenseCategory.OTHER
        }
    }
}
