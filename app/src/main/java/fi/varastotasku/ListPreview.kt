package fi.varastotasku

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File

object ListPreview {
    fun createFile(context: Context,inventory: Inventory,boxes: List<String>,photos: Boolean,asText: Boolean): File {
        val folder = File(context.cacheDir,"list-previews").apply { check(isDirectory || mkdirs()) }
        val cutoff = System.currentTimeMillis()-24L*60*60*1000
        folder.listFiles()?.filter { it.isFile && it.name.startsWith("luettelo-") && it.lastModified() < cutoff }?.forEach { it.delete() }
        val file = File.createTempFile("luettelo-",if (asText) ".txt" else ".pdf",folder)
        try {
            if (asText) file.writeText(InventoryText.create(inventory,boxes),Charsets.UTF_8)
            else InventoryPdf(context).write(file,inventory,boxes,photos)
            return file
        } catch (error: Exception) { file.delete(); throw error }
    }
    fun intent(uri: Uri,mime: String) = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri,mime)
        clipData = ClipData.newRawUri("Sisältöluettelon esikatselu",uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
