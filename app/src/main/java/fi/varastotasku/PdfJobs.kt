package fi.varastotasku

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import java.io.File

/** PDF-vienti jatkuu näytön uudelleenluonnin yli. Varastoon ei kirjoiteta. */
class PdfJobs(private val app: VarastoApp) {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<() -> Unit>()
    var inventory: Inventory? = null; private set
    var busy = false; private set
    var message = ""; private set
    data class Preview(val uri: Uri,val mime: String)
    private var pendingPreview: Preview? = null
    fun takePreview(): Preview? = pendingPreview.also { pendingPreview = null }
    fun preview(boxes: List<String>,photos: Boolean,asText: Boolean) {
        if (busy || app.backups.busy || app.deletion.busy || app.imports.busy) return
        busy = true; message = "Valmistellaan esikatselua…"; notifyChanged()
        app.io.execute {
            val result = runCatching {
                val file = ListPreview.createFile(app,app.store.snapshot(),boxes,photos,asText)
                Preview(androidx.core.content.FileProvider.getUriForFile(app,"${app.packageName}.photos",file),if (asText) "text/plain" else "application/pdf")
            }
            main.post {
                busy = false
                result.onSuccess {
                    pendingPreview = it
                    message = "Esikatselu valmis. Tallenna luettelo erikseen Tallenna luettelo -painikkeella."
                }.onFailure { message = "Esikatselun luonti epäonnistui: ${it.message}" }
                notifyChanged()
            }
        }
    }
    fun observe(listener: () -> Unit) { listeners.add(listener); listener() }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    private fun notifyChanged() { listeners.toList().forEach { it() } }
    fun load() {
        if (busy) return
        busy = true; message = "Avataan varastoa…"; notifyChanged()
        app.io.execute {
            val result = runCatching { app.store.snapshot() }
            main.post {
                busy = false
                result.onSuccess { inventory = it; message = "" }.onFailure { inventory = null; message = "Varaston avaaminen epäonnistui: ${it.message}" }
                notifyChanged()
            }
        }
    }
    fun export(uri: Uri,boxes: List<String>,photos: Boolean,asText: Boolean = false) {
        if (busy || app.backups.busy || app.deletion.busy || app.imports.busy) return
        val format = if (asText) "TXT" else "PDF"
        busy = true; message = "Luodaan ja tallennetaan $format-luetteloa…"; notifyChanged()
        app.io.execute {
            val result = runCatching {
                val file = File.createTempFile("sisaltoluettelo-",if (asText) ".txt" else ".pdf",app.cacheDir)
                try {
                    val inventory = app.store.snapshot()
                    if (asText) file.writeText(InventoryText.create(inventory,boxes),Charsets.UTF_8)
                    else InventoryPdf(app).write(file,inventory,boxes,photos)
                    app.contentResolver.openOutputStream(uri,"w")?.use { output -> file.inputStream().use { it.copyTo(output) } }
                        ?: error("Tallennuspaikkaa ei voitu avata")
                } finally { file.delete() }
            }
            if (result.isFailure) runCatching { DocumentsContract.deleteDocument(app.contentResolver,uri) }
            main.post {
                busy = false
                message = if (result.isSuccess) "$format-luettelo tallennettu." else "$format:n tallennus epäonnistui: ${result.exceptionOrNull()?.message}"
                notifyChanged()
            }
        }
    }
}
