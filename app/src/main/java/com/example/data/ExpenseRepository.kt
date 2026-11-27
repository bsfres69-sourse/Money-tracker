package com.example.data

import android.content.Context
import com.example.model.BudgetSettings
import com.example.model.CurrencyOption
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ExpenseRepository private constructor(
    private val db: FirebaseFirestore?,
    private val auth: FirebaseAuth?,
    private val localContext: Context?
) {
    constructor(db: FirebaseFirestore, auth: FirebaseAuth = Firebase.auth) : this(
        db = db,
        auth = auth,
        localContext = null
    )

    companion object {
        fun create(context: Context): ExpenseRepository {
            val appContext = context.applicationContext
            return if (isFirebaseConfigured(appContext)) {
                val dbId = getFirestoreDatabaseId(appContext)
                val firestore = if (dbId != null) {
                    FirebaseFirestore.getInstance(dbId)
                } else {
                    FirebaseFirestore.getInstance()
                }
                ExpenseRepository(db = firestore, auth = Firebase.auth, localContext = null)
            } else {
                ExpenseRepository(db = null, auth = null, localContext = appContext)
            }
        }

        fun local(context: Context): ExpenseRepository = ExpenseRepository(
            db = null,
            auth = null,
            localContext = context.applicationContext
        )
    }

    private fun requireUserId(): String =
        auth?.currentUser?.uid
            ?: throw IllegalStateException("Требуется вход через Google для работы с расходами.")

    fun observeExpenses(userId: String): Flow<List<Expense>> {
        val localCtx = localContext
        val firestore = db
        if (firestore == null && localCtx != null) {
            return LocalExpenseStore.observeExpenses(localCtx)
        }
        val activeDb = checkNotNull(firestore)
        return flow {
            require(userId.isNotBlank()) { "User ID must not be blank" }
            val path = "users/$userId/expenses"
            emitAll(
                activeDb.collection("users")
                    .document(userId)
                    .collection("expenses")
                    .orderBy("spentAtMillis", Query.Direction.DESCENDING)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            Expense::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth?.currentUser?.uid == userId) {
                            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                        }
                        throw error
                    }
            )
        }
    }

    fun observeBudgetSettings(userId: String): Flow<BudgetSettings?> {
        val localCtx = localContext
        val firestore = db
        if (firestore == null && localCtx != null) {
            return LocalExpenseStore.observeBudgetSettings(localCtx)
        }
        val activeDb = checkNotNull(firestore)
        return flow {
            require(userId.isNotBlank()) { "User ID must not be blank" }
            val path = "users/$userId/settings/budget"
            emitAll(
                activeDb.collection("users")
                    .document(userId)
                    .collection("settings")
                    .document("budget")
                    .snapshots()
                    .map { snapshot ->
                        if (snapshot.exists()) {
                            snapshot.toObject(
                                BudgetSettings::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        } else {
                            null
                        }
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val exceptionToLog = firestoreError ?: (error as? Exception)
                        if (exceptionToLog != null && auth?.currentUser?.uid == userId) {
                            handleFirestoreError(exceptionToLog, OperationType.GET, path)
                        }
                        throw error
                    }
            )
        }
    }

    suspend fun addExpense(
        userId: String,
        title: String,
        amount: Double,
        category: ExpenseCategory,
        note: String?,
        spentAtMillis: Long
    ): Result<Unit> {
        val localCtx = localContext
        val firestore = db
        if (firestore == null && localCtx != null) {
            return LocalExpenseStore.addExpense(localCtx, title, amount, category, note, spentAtMillis)
        }
        val activeDb = checkNotNull(firestore)
        var docPath = "users/$userId/expenses"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Пользователь изменился; запись отменена." }
            val cleanTitle = title.trim()
            require(cleanTitle.length in 1..80) { "Название должно быть от 1 до 80 символов." }
            require(amount > 0.0 && amount <= 100_000_000.0) { "Сумма должна быть больше 0." }
            require(spentAtMillis > 0L) { "Некорректная дата расхода." }

            val docRef = activeDb.collection("users").document(uid).collection("expenses").document()
            docPath = docRef.path
            val payload = Expense.toCreateMap(
                userId = uid,
                title = cleanTitle,
                amount = amount,
                category = category,
                note = note,
                spentAtMillis = spentAtMillis
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateExpense(
        userId: String,
        expenseId: String,
        title: String,
        amount: Double,
        category: ExpenseCategory,
        note: String?,
        spentAtMillis: Long
    ): Result<Unit> {
        val localCtx = localContext
        val firestore = db
        if (firestore == null && localCtx != null) {
            return LocalExpenseStore.updateExpense(localCtx, expenseId, title, amount, category, note, spentAtMillis)
        }
        val activeDb = checkNotNull(firestore)
        val docPath = "users/$userId/expenses/$expenseId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Пользователь изменился; обновление отменено." }
            require(expenseId.isNotBlank()) { "Некорректный ID расхода." }
            val cleanTitle = title.trim()
            require(cleanTitle.length in 1..80) { "Название должно быть от 1 до 80 символов." }
            require(amount > 0.0 && amount <= 100_000_000.0) { "Сумма должна быть больше 0." }
            require(spentAtMillis > 0L) { "Некорректная дата расхода." }

            val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }?.take(240)
            val updates = mapOf(
                "title" to cleanTitle,
                "amount" to amount,
                "category" to category.name,
                "note" to (cleanNote ?: FieldValue.delete()),
                "spentAtMillis" to spentAtMillis,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            activeDb.collection("users")
                .document(uid)
                .collection("expenses")
                .document(expenseId)
                .update(updates)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteExpense(userId: String, expenseId: String): Result<Unit> {
        val localCtx = localContext
        val firestore = db
        if (firestore == null && localCtx != null) {
            return LocalExpenseStore.deleteExpense(localCtx, expenseId)
        }
        val activeDb = checkNotNull(firestore)
        val docPath = "users/$userId/expenses/$expenseId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Пользователь изменился; удаление отменено." }
            require(expenseId.isNotBlank()) { "Некорректный ID расхода." }

            activeDb.collection("users")
                .document(uid)
                .collection("expenses")
                .document(expenseId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveBudgetSettings(
        userId: String,
        monthlyLimit: Double,
        savingsGoal: Double,
        currency: CurrencyOption
    ): Result<Unit> {
        val localCtx = localContext
        val firestore = db
        if (firestore == null && localCtx != null) {
            return LocalExpenseStore.saveBudgetSettings(localCtx, monthlyLimit, savingsGoal, currency)
        }
        val activeDb = checkNotNull(firestore)
        val docPath = "users/$userId/settings/budget"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Пользователь изменился; сохранение отменено." }
            require(monthlyLimit > 0.0 && monthlyLimit <= 100_000_000.0) {
                "Лимит бюджета должен быть больше 0."
            }
            require(savingsGoal >= 0.0 && savingsGoal <= 100_000_000.0) {
                "Цель накоплений не может быть отрицательной."
            }

            val docRef = activeDb.collection("users")
                .document(uid)
                .collection("settings")
                .document("budget")

            val existingSnapshot = docRef.get().await()
            if (existingSnapshot.exists()) {
                docRef.update(
                    mapOf(
                        "monthlyLimit" to monthlyLimit,
                        "savingsGoal" to savingsGoal,
                        "currencyCode" to currency.code,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "monthlyLimit" to monthlyLimit,
                        "savingsGoal" to savingsGoal,
                        "currencyCode" to currency.code,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}
