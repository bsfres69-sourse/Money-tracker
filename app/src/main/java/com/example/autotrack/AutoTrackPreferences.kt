package com.example.autotrack

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.example.model.ExpenseCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class CapturedTransaction(
    val id: String,
    val title: String,
    val amount: Double,
    val category: ExpenseCategory,
    val sourceBank: String,
    val capturedAtMillis: Long
)

object AutoTrackPreferences {
    private const val PREFS_NAME = "kopilka_autotrack_prefs"
    private const val KEY_ENABLED = "auto_track_enabled"
    private const val KEY_AUTO_SAVE = "auto_save_immediate"
    private const val KEY_PENDING_JSON = "pending_captured_json"
    private const val KEY_LAST_CAPTURED_SUMMARY = "last_captured_summary"
    private const val KEY_DEDUP_JSON = "recent_dedup_json"
    private const val DEDUP_WINDOW_MS = 120_000L

    private val _pendingFlow = MutableStateFlow<List<CapturedTransaction>>(emptyList())
    val pendingFlow: StateFlow<List<CapturedTransaction>> = _pendingFlow.asStateFlow()

    private val _lastSummaryFlow = MutableStateFlow<String?>(null)
    val lastSummaryFlow: StateFlow<String?> = _lastSummaryFlow.asStateFlow()

    fun isNotificationAccessGranted(context: Context): Boolean {
        val enabledListeners = NotificationManagerCompat.getEnabledListenerPackages(context)
        if (enabledListeners.contains(context.packageName)) return true
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            ?: return false
        val expected = ComponentName(context, BankNotificationListenerService::class.java).flattenToString()
        return flat.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun isAutoTrackEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setAutoTrackEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun isAutoSaveImmediate(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_SAVE, true)

    fun setAutoSaveImmediate(context: Context, immediate: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SAVE, immediate)
            .apply()
    }

    fun refreshState(context: Context) {
        _pendingFlow.value = readPending(context)
        _lastSummaryFlow.value = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_CAPTURED_SUMMARY, null)
    }

    fun recordLastCaptured(context: Context, summary: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_CAPTURED_SUMMARY, summary)
            .apply()
        _lastSummaryFlow.value = summary
    }

    @Synchronized
    fun isDuplicateAndMark(context: Context, key: String, nowMillis: Long): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_DEDUP_JSON, "{}") ?: "{}"
        val json = try {
            JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }

        val fresh = JSONObject()
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val ts = json.optLong(k, 0L)
            if (nowMillis - ts < DEDUP_WINDOW_MS) {
                fresh.put(k, ts)
            }
        }

        val lastTs = fresh.optLong(key, -1L)
        if (lastTs > 0L && nowMillis - lastTs < DEDUP_WINDOW_MS) {
            return true
        }

        fresh.put(key, nowMillis)
        prefs.edit().putString(KEY_DEDUP_JSON, fresh.toString()).apply()
        return false
    }

    @Synchronized
    fun addPending(context: Context, item: CapturedTransaction) {
        val current = readPending(context).toMutableList()
        current.add(0, item)
        val trimmed = current.take(30)
        writePending(context, trimmed)
    }

    @Synchronized
    fun removePending(context: Context, id: String) {
        val updated = readPending(context).filterNot { it.id == id }
        writePending(context, updated)
    }

    @Synchronized
    fun readPending(context: Context): List<CapturedTransaction> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PENDING_JSON, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        CapturedTransaction(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            amount = obj.getDouble("amount"),
                            category = ExpenseCategory.fromRaw(obj.optString("category")),
                            sourceBank = obj.optString("sourceBank", "Банк"),
                            capturedAtMillis = obj.optLong("capturedAtMillis", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writePending(context: Context, list: List<CapturedTransaction>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("amount", item.amount)
                    put("category", item.category.name)
                    put("sourceBank", item.sourceBank)
                    put("capturedAtMillis", item.capturedAtMillis)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_JSON, arr.toString())
            .apply()
        _pendingFlow.value = list
    }
}
