package fi.varastotasku

import android.os.Handler
import android.os.Looper
import java.io.File

/** Application-owned import state survives Activity recreation. UI state uses the main thread. */
class PhotoImports(
    private val app: VarastoApp,
    private val store: InventoryStore = app.store,
    private val photos: LocalPhotos = app.localPhotos
) {
    data class Result(val box: String,val target: String,val photo: String?,val error: String?)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = linkedSetOf<() -> Unit>()
    private var result: Result? = null
    var busy = false; private set
    val drafts = mutableMapOf<String,String>()
    fun observe(listener: () -> Unit) { listeners.add(listener); listener() }
    fun remove(listener: () -> Unit) { listeners.remove(listener) }
    fun takeResult(): Result? = result.also { result = null }
    fun releaseDraft(box: String) {
        val photo = drafts.remove(box) ?: return
        photos.release(photo)
        app.io.execute { runCatching { store.discardImportedPhoto(photo); photos.cleanPending() } }
    }
    fun start(box: String,target: String,uris: List<String>,camera: File?) {
        if (busy) return
        busy = true
        app.io.execute {
            val copies = mutableListOf<String>()
            val outcome = runCatching {
                require(target == "box" || target == "item")
                uris.forEach {
                    val photo = photos.copyPhoto(it,compressCamera=camera != null)
                    copies.add(photo); photos.protect(photo)
                }
                if (target == "item") store.attach(box,copies)
                copies.first()
            }
            if (target != "box" || outcome.isFailure) copies.forEach {
                photos.release(it); runCatching { store.discardImportedPhoto(it) }
            }
            camera?.let {
                val uri = androidx.core.content.FileProvider.getUriForFile(app,"${app.packageName}.photos",it).toString()
                photos.release(uri)
                runCatching { store.discardImportedPhoto(uri) }
            }
            runCatching { photos.cleanPending() }
            main.post {
                busy = false
                if (target == "box" && outcome.isSuccess) {
                    if (drafts[box] != outcome.getOrThrow()) releaseDraft(box)
                    drafts[box] = outcome.getOrThrow()
                }
                result = Result(box,target,outcome.getOrNull(),outcome.exceptionOrNull()?.message)
                listeners.toList().forEach { it() }
            }
        }
    }
}
