package com.fajralarm.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class AlarmRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("alarm_repo_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    companion object {
        private const val TAG = "AlarmRepository"
        private const val KEY_ALARMS = "key_alarms_list"
        private const val KEY_HISTORY = "key_alarm_history"
        private const val KEY_SETTINGS = "key_global_settings"
        private const val KEY_ONBOARDING = "key_has_completed_onboarding"
        private const val KEY_CUSTOM_SOUNDS = "key_custom_sounds"
        private const val KEY_PENDING_WAKE_UP_CHECKS = "key_pending_wake_up_checks"
    }

    // --- ALARMS MANAGEMENT ---

    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    fun getAllAlarms(): List<AlarmModel> {
        val json = prefs.getString(KEY_ALARMS, null) ?: return emptyList()
        val type = object : TypeToken<List<AlarmModel>>() {}.type
        return try {
            val rawList = gson.fromJson<List<AlarmModel>>(json, type) ?: emptyList()
            rawList.mapNotNull { alarm ->
                if (alarm == null) return@mapNotNull null
                val safeSound = SoundCatalog.sanitizeSoundId(alarm.soundResName)
                alarm.copy(
                    id = alarm.id ?: java.util.UUID.randomUUID().toString(),
                    label = alarm.label ?: "",
                    daysOfWeek = alarm.daysOfWeek ?: emptyList(),
                    missionType = alarm.missionType ?: MissionType.MATH,
                    typingQuote = alarm.typingQuote ?: "I am awake, energized, and ready for today!",
                    soundResName = safeSound
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse saved alarms list", e)
            emptyList()
        }
    }

    // --- CUSTOM SOUNDS MANAGEMENT ---

    fun getCustomSounds(): List<CustomSoundItem> {
        val json = prefs.getString(KEY_CUSTOM_SOUNDS, null) ?: return emptyList()
        val type = object : TypeToken<List<CustomSoundItem>>() {}.type
        return try {
            gson.fromJson<List<CustomSoundItem>>(json, type) ?: emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse custom sounds list", e)
            emptyList()
        }
    }

    fun addCustomSound(item: CustomSoundItem) {
        val current = getCustomSounds().filterNot { it.id == item.id }.toMutableList()
        current.add(0, item)
        prefs.edit().putString(KEY_CUSTOM_SOUNDS, gson.toJson(current)).apply()
    }

    fun deleteCustomSound(id: String) {
        val updated = getCustomSounds().filterNot { it.id == id }
        prefs.edit().putString(KEY_CUSTOM_SOUNDS, gson.toJson(updated)).apply()
    }

    fun getAlarmById(id: String): AlarmModel? {
        if (id.isBlank()) return null
        return getAllAlarms().firstOrNull { it.id == id }
    }

    fun saveOrUpdateAlarm(alarm: AlarmModel) {
        val sanitized = alarm.copy(
            hour = alarm.hour.coerceIn(0, 23),
            minute = alarm.minute.coerceIn(0, 59),
            volume = alarm.volume.coerceIn(0.05f, 1.0f),
            wakeUpCheckMinutes = alarm.wakeUpCheckMinutes.coerceIn(1, 30)
        )
        val current = getAllAlarms().toMutableList()
        val index = current.indexOfFirst { it.id == sanitized.id }
        if (index != -1) {
            current[index] = sanitized
        } else {
            current.add(sanitized)
        }
        prefs.edit().putString(KEY_ALARMS, gson.toJson(current)).apply()
    }

    fun deleteAlarm(id: String) {
        val current = getAllAlarms().filter { it.id != id }
        prefs.edit().putString(KEY_ALARMS, gson.toJson(current)).apply()
    }

    // --- ONBOARDING (FTUX) ---

    fun hasCompletedOnboarding(): Boolean {
        return prefs.getBoolean(KEY_ONBOARDING, false)
    }

    fun setCompletedOnboarding(completed: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING, completed).apply()
    }

    // --- HISTORY & STATS MANAGEMENT ---

    fun getAllHistory(): List<AlarmHistoryRecord> {
        val json = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        val type = object : TypeToken<List<AlarmHistoryRecord>>() {}.type
        return try {
            gson.fromJson<List<AlarmHistoryRecord>>(json, type) ?: emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse alarm history", e)
            emptyList()
        }
    }

    fun addHistoryRecord(record: AlarmHistoryRecord) {
        val current = getAllHistory().toMutableList()
        current.add(0, record) // newest first
        if (current.size > 100) current.removeAt(current.lastIndex) // keep last 100
        prefs.edit().putString(KEY_HISTORY, gson.toJson(current)).apply()
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    // --- GLOBAL SETTINGS ---

    fun getGlobalSettings(): AppGlobalSettings {
        val json = prefs.getString(KEY_SETTINGS, null) ?: return AppGlobalSettings()
        return try {
            gson.fromJson(json, AppGlobalSettings::class.java) ?: AppGlobalSettings()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse global settings", e)
            AppGlobalSettings()
        }
    }

    fun saveGlobalSettings(settings: AppGlobalSettings) {
        prefs.edit().putString(KEY_SETTINGS, gson.toJson(settings)).apply()
    }

    // --- PENDING WAKE-UP CHECKS ---

    @Suppress("SENSELESS_COMPARISON", "USELESS_ELVIS")
    fun getPendingWakeUpChecks(): List<PendingWakeUpCheck> {
        val json = prefs.getString(KEY_PENDING_WAKE_UP_CHECKS, null) ?: return emptyList()
        val type = object : TypeToken<List<PendingWakeUpCheck>>() {}.type
        return try {
            val rawList = gson.fromJson<List<PendingWakeUpCheck>>(json, type) ?: emptyList()
            rawList.mapNotNull { item ->
                if (item == null || item.alarmId.isNullOrBlank()) return@mapNotNull null
                item.copy(alarmLabel = item.alarmLabel ?: "")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse pending wake-up checks", e)
            emptyList()
        }
    }

    fun getPendingWakeUpCheck(alarmId: String): PendingWakeUpCheck? {
        if (alarmId.isBlank()) return null
        return getPendingWakeUpChecks().firstOrNull { it.alarmId == alarmId }
    }

    fun upsertPendingWakeUpCheck(check: PendingWakeUpCheck) {
        val current = getPendingWakeUpChecks().filterNot { it.alarmId == check.alarmId }.toMutableList()
        current.add(check)
        prefs.edit().putString(KEY_PENDING_WAKE_UP_CHECKS, gson.toJson(current)).apply()
    }

    fun removePendingWakeUpCheck(alarmId: String) {
        val updated = getPendingWakeUpChecks().filterNot { it.alarmId == alarmId }
        prefs.edit().putString(KEY_PENDING_WAKE_UP_CHECKS, gson.toJson(updated)).apply()
    }
}
