package fi.varastotasku

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import java.io.File

/** Työ ei katkea näytön kiertoon. UI-tila ja kuuntelijat käsitellään pääsäikeessä. */
class BackupJobs(private val app: VarastoApp) {
    val history = BackupHistory(app)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<() -> Unit>()
    private val archive get() = BackupArchive(app,app.store)
    var busy = false; private set
    var message = "Puhelimen vaihtoa varten varmuuskopio täytyy tallentaa paikkaan, josta saat sen uuteen puhelimeen, esimerkiksi siirrettävälle muistikortille, tietokoneelle tai pilvitallennukseen. Pelkkä kopio vanhan puhelimen sisäisessä muistissa ei riitä."; private set
    var prepared: PreparedRestore? = null; private set
    var restoreGeneration = 0L; private set
    private var pendingSend: Uri? = null
    var currentFingerprint: String? = null; private set
    private var fingerprintRequest = 0
    fun refreshCurrent() {
        val request = ++fingerprintRequest
        currentFingerprint = null; notifyChanged()
        app.io.execute {
            val fingerprint = runCatching {
                InventoryFingerprint.calculate(app.store.snapshot()) { photo ->
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    app.contentResolver.openInputStream(Uri.parse(photo))?.use { input ->
                        val buffer = ByteArray(64*1024)
                        while (true) {
                            val count = input.read(buffer); if (count < 0) break
                            digest.update(buffer,0,count)
                        }
                    } ?: error("Kuvaa ei voitu lukea")
                    digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                }
            }.getOrNull()
            main.post { if (request == fingerprintRequest) { currentFingerprint = fingerprint; notifyChanged() } }
        }
    }
    fun takePendingSend(): Uri? = pendingSend.also { pendingSend = null }
    fun prepareSend() = run("Valmistellaan varmuuskopiota lähetettäväksi…","Varmuuskopion luonti epäonnistui. Tarkista kuvien saatavuus ja vapaa tallennustila. Nykyinen varasto säilyi.",{
        BackupTransfer(app,app.store).prepare()
    }) { copy ->
        history.recordPrepared(copy.summary)
        pendingSend = copy.uri
        message = "Varmuuskopio on valmis lähetettäväksi. ${copy.summary.description()}. Valitse kohdesovellus ja vahvista tallennus siellä."
    }
    fun observe(listener: () -> Unit) { listeners.add(listener); listener() }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    private fun notifyChanged() { listeners.toList().forEach { it() } }
    private fun <T> run(status: String,failure: String,work: () -> T,done: (T) -> Unit) {
        if (busy || app.deletion.busy || app.pdf.busy) return
        fingerprintRequest++; currentFingerprint = null
        busy = true; message = status; notifyChanged()
        app.io.execute {
            val result = runCatching(work)
            main.post {
                busy = false
                result.onSuccess(done).onFailure { message = failure }
                refreshCurrent()
            }
        }
    }
    fun export(uri: Uri) = run("Luodaan ja tallennetaan varmuuskopiota…","Tallennus epäonnistui. Tarkista kuvien saatavuus, tallennuspaikka ja vapaa tila. Nykyinen varasto säilyi.",{
        val file = File.createTempFile("varastotasku-backup-",".zip",app.cacheDir)
        try {
            val summary = archive.write(file)
            app.contentResolver.openOutputStream(uri,"w")?.use { output -> file.inputStream().use { it.copyTo(output) } }
                ?: error("Tallennuspaikkaa ei voitu avata")
            summary
        } catch(error: Exception) {
            runCatching { DocumentsContract.deleteDocument(app.contentResolver,uri) }
            throw error
        } finally { file.delete() }
    }) { summary ->
        history.recordSaved(summary)
        message = "Varmuuskopio tallennettu. ${summary.description()}."
    }
    fun inspect(uri: Uri) {
        if (busy) return
        cancelPrepared(false)
        run("Tarkistetaan varmuuskopion tiedot ja kuvat…","Tiedostoa ei voitu lukea tai se ei ole kelvollinen VarastoTaskun varmuuskopio. Nykyistä varastoa ei muutettu.",{
            app.contentResolver.openInputStream(uri)?.use { archive.inspect(it) } ?: error("Tiedostoa ei voitu avata")
        }) { result -> prepared = result; message = "Kopio on tarkistettu. ${result.summary.description()}." }
    }
    fun cancelPrepared(updateMessage: Boolean = true) {
        if (busy) return
        val previous = prepared; prepared = null
        if (previous != null) app.io.execute { previous.dispose() }
        if (updateMessage) { message = "Palautus peruttu. Nykyinen varasto säilyi."; notifyChanged() }
    }
    fun restore() {
        if (busy) return
        val copy = prepared ?: return
        prepared = null
        run("Palautetaan varastoa…","Palautus epäonnistui. Nykyinen varasto säilyi. Tarkista vapaa tallennustila ja valitse kopio uudelleen.",{ archive.restore(copy); copy.summary }) { summary ->
            restoreGeneration++; message = "Varasto palautettu. ${summary.description()}."
        }
    }
}
