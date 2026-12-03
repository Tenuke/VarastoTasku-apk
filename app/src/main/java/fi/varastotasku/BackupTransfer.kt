package fi.varastotasku

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

data class OutgoingBackup(val uri: Uri,val summary: BackupSummary)

/** Lähetettävä tiedosto säilytetään, jotta kohdesovellus voi lukea sen myös taustalla. */
class BackupTransfer(private val context: Context,private val store: InventoryStore) {
    fun prepare(): OutgoingBackup {
        val root = File(context.cacheDir,"outgoing-backups").apply { check(isDirectory || mkdirs()) }.canonicalFile
        val cutoff = System.currentTimeMillis()-7L*24*60*60*1000
        root.listFiles()?.filter { it.isDirectory && it.name.matches(Regex("[a-f0-9-]{36}")) && it.canonicalFile.parentFile == root && it.lastModified() < cutoff }
            ?.forEach { it.deleteRecursively() }
        val folder = File(root,UUID.randomUUID().toString()).apply { check(mkdirs()) }
        val name = "VarastoTasku-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))}.zip"
        val file = File(folder,name)
        try {
            val summary = BackupArchive(context,store).write(file)
            val uri = FileProvider.getUriForFile(context,"${context.packageName}.photos",file)
            return OutgoingBackup(uri,summary)
        } catch(error: Exception) { folder.deleteRecursively(); throw error }
    }
    companion object {
        fun intent(uri: Uri) = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newRawUri("VarastoTaskun varmuuskopio",uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
