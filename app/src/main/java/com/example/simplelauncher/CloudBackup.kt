package com.example.simplelauncher

import android.app.backup.BackupAgentHelper
import android.app.backup.BackupManager
import android.app.backup.SharedPreferencesBackupHelper
import android.content.Context

/**
 * Cloud sync via Android Backup Service (key/value): the files in [SYNCED_PREFS] are uploaded to the phone's Google
 * account and restored automatically when the app is installed again (signed with the same key).
 * Secrets (bank consents/sessions in "bank" and "bank_*"), cached weather/prayer data and location are never included;
 * the same files are also excluded in res/xml/backup_rules.xml and res/xml/data_extraction_rules.xml.
 */
class LauncherBackupAgent : BackupAgentHelper() {
    override fun onCreate() {
        addHelper("prefs", SharedPreferencesBackupHelper(this, *SYNCED_PREFS))
    }

    companion object {
        /** Layout (order, folders, pinned shortcuts), home settings, market list, bank list and thresholds. */
        val SYNCED_PREFS = arrayOf("layout", "home_settings", "markets", "bank_list", "bank_thresholds")

        /** Tells the system that synced data changed; it schedules the upload itself (batched, usually within hours). */
        fun changed(context: Context) {
            runCatching { BackupManager(context).dataChanged() }
        }
    }
}
