package gamalsolutions.gamalprojects.autosavecontactscrm.database

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DatabaseBackupResult(
    val backupDir: File,
    val copiedFiles: List<File>
)

object DatabaseBackupHelper {
    const val DB_NAME = "autosave_contacts_crm_db"

    /**
     * Backs up the SQLite database plus `-wal` and `-shm` companion files
     * into an app-private backup directory before schema upgrades or on user request.
     */
    fun backupDatabaseFiles(
        context: Context,
        tag: String = "manual",
        dbName: String = DB_NAME
    ): DatabaseBackupResult {
        val dbFile = context.getDatabasePath(dbName)
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val backupDir = File(context.filesDir, "db_backups/${tag}_$timestamp").apply {
            mkdirs()
        }
        val copied = mutableListOf<File>()
        val candidates = listOf(
            dbFile,
            File("${dbFile.absolutePath}-wal"),
            File("${dbFile.absolutePath}-shm")
        )
        for (src in candidates) {
            if (src.exists() && src.isFile) {
                val dest = File(backupDir, src.name)
                src.copyTo(dest, overwrite = true)
                copied.add(dest)
            }
        }
        return DatabaseBackupResult(backupDir = backupDir, copiedFiles = copied)
    }

    fun backupPreUpgradeIfNeeded(context: Context, markerKey: String = "pre_v5_backup_done") {
        try {
            val prefs = context.getSharedPreferences("db_migration_backups", Context.MODE_PRIVATE)
            if (prefs.getBoolean(markerKey, false)) return
            val dbFile = context.getDatabasePath(DB_NAME)
            if (dbFile.exists() && dbFile.length() > 0L) {
                backupDatabaseFiles(context, tag = "pre_v5")
            }
            prefs.edit().putBoolean(markerKey, true).apply()
        } catch (_: Exception) {
        }
    }
}
