package fi.varastotasku

import android.content.Context

/** Tallennus ja lähetykseen valmistelu ovat erillisiä tapahtumia; kohdesovelluksen tulosta ei arvata. */
class BackupHistory(context: Context) {
    private val preferences = context.getSharedPreferences("backup-history",Context.MODE_PRIVATE)
    val savedAt: String? get() = preferences.getString("saved-at",null)
    val preparedAt: String? get() = preferences.getString("prepared-at",null)
    val savedFingerprint: String? get() = preferences.getString("saved-fingerprint",null)
    val preparedFingerprint: String? get() = preferences.getString("prepared-fingerprint",null)
    fun recordSaved(summary: BackupSummary) {
        preferences.edit().putString("saved-at",summary.createdAt).putString("saved-fingerprint",summary.fingerprint).apply()
    }
    fun recordPrepared(summary: BackupSummary) {
        preferences.edit().putString("prepared-at",summary.createdAt).putString("prepared-fingerprint",summary.fingerprint).apply()
    }
}
