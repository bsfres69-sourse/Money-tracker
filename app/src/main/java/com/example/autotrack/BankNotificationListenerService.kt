package com.example.autotrack

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.R
import com.example.data.ExpenseRepository
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

private const val TAG = "BankNotifListener"

class BankNotificationListenerService : NotificationListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        AutoTrackPreferences.refreshState(applicationContext)
        Log.d(TAG, "Notification listener connected.")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotif = sbn ?: return
        val pkg = statusBarNotif.packageName ?: return
        if (pkg == applicationContext.packageName) return
        if (!AutoTrackPreferences.isAutoTrackEnabled(applicationContext)) return

        val extras = statusBarNotif.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val body = bigText?.takeIf { it.isNotBlank() } ?: shortText

        val parsed = BankNotificationParser.parse(pkg, title, body) ?: return
        val now = System.currentTimeMillis()
        val dedupKey = "${pkg}_${parsed.amount.roundToInt()}_${parsed.title.lowercase()}"
        if (AutoTrackPreferences.isDuplicateAndMark(applicationContext, dedupKey, now)) {
            return
        }

        val captured = CapturedTransaction(
            id = UUID.randomUUID().toString(),
            title = parsed.title,
            amount = parsed.amount,
            category = parsed.category,
            sourceBank = parsed.sourceBank,
            capturedAtMillis = statusBarNotif.postTime.takeIf { it > 0L } ?: now
        )

        val immediate = AutoTrackPreferences.isAutoSaveImmediate(applicationContext)
        if (!immediate) {
            AutoTrackPreferences.addPending(applicationContext, captured)
            AutoTrackPreferences.recordLastCaptured(
                applicationContext,
                "Найдено: ${captured.title} (${captured.amount.roundToInt()})"
            )
            return
        }

        serviceScope.launch {
            val savedToCloud = trySaveToFirestore(captured)
            if (savedToCloud) {
                AutoTrackPreferences.recordLastCaptured(
                    applicationContext,
                    "Авто-запись: ${captured.title} • ${captured.amount.roundToInt()}"
                )
            } else {
                // Queue locally if user isn't signed in or offline, so no expense is lost
                AutoTrackPreferences.addPending(applicationContext, captured)
                AutoTrackPreferences.recordLastCaptured(
                    applicationContext,
                    "В очереди: ${captured.title} • ${captured.amount.roundToInt()}"
                )
            }
        }
    }

    private suspend fun trySaveToFirestore(captured: CapturedTransaction): Boolean {
        return try {
            if (FirebaseApp.getApps(applicationContext).isEmpty()) {
                FirebaseApp.initializeApp(applicationContext)
            }
            val uid = Firebase.auth.currentUser?.uid ?: return false
            val dbId = applicationContext.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            val repo = ExpenseRepository(db)
            val result = repo.addExpense(
                userId = uid,
                title = captured.title,
                amount = captured.amount,
                category = captured.category,
                note = "Авто-учёт • ${captured.sourceBank}",
                spentAtMillis = captured.capturedAtMillis
            )
            result.isSuccess
        } catch (e: Exception) {
            Log.w(TAG, "Auto-save deferred to local queue: ${e.message}")
            false
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
