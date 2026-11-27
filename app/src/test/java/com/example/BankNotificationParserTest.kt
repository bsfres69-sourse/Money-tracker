package com.example

import com.example.autotrack.BankNotificationParser
import com.example.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BankNotificationParserTest {

    @Test
    fun parsesTBankPurchaseAndStripsBalance() {
        val parsed = BankNotificationParser.parse(
            packageName = "com.idamob.tinkoff.android",
            notificationTitle = "Т-Банк",
            notificationText = "Покупка, 450 ₽. Пятёрочка. Доступно 12 340 ₽"
        )
        assertNotNull(parsed)
        assertEquals(450.0, parsed!!.amount, 0.01)
        assertEquals("Пятёрочка", parsed.title)
        assertEquals(ExpenseCategory.FOOD, parsed.category)
        assertEquals("Т-Банк", parsed.sourceBank)
    }

    @Test
    fun parsesSberbankDecimalAmountAndCategory() {
        val parsed = BankNotificationParser.parse(
            packageName = "ru.sberbankmobile",
            notificationTitle = "СберБанк",
            notificationText = "Оплата 1 290,50 ₽ Яндекс Go Баланс: 54 000 ₽"
        )
        assertNotNull(parsed)
        assertEquals(1290.50, parsed!!.amount, 0.01)
        assertEquals(ExpenseCategory.TRANSPORT, parsed.category)
        assertEquals("СберБанк", parsed.sourceBank)
    }

    @Test
    fun rejectsOtpVerificationNotifications() {
        val parsed = BankNotificationParser.parse(
            packageName = "ru.sberbankmobile",
            notificationTitle = "СберБанк",
            notificationText = "Никому не сообщайте код 4819 для подтверждения оплаты 2 500 ₽"
        )
        assertNull(parsed)
    }

    @Test
    fun rejectsIncomingDepositsAndCashback() {
        val parsed = BankNotificationParser.parse(
            packageName = "com.idamob.tinkoff.android",
            notificationTitle = "Т-Банк",
            notificationText = "Пополнение, 15 000 ₽. Зарплата. Доступно 42 000 ₽"
        )
        assertNull(parsed)
    }

    @Test
    fun parsesSharedTextWithoutPackageName() {
        val parsed = BankNotificationParser.parse(
            packageName = "",
            notificationTitle = null,
            notificationText = "Списание 399 ₽ — Spotify"
        )
        assertNotNull(parsed)
        assertEquals(399.0, parsed!!.amount, 0.01)
        assertEquals(ExpenseCategory.SUBSCRIPTIONS, parsed.category)
    }
}
