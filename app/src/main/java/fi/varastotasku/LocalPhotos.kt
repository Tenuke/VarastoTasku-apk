package fi.varastotasku

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Kutsu IO-jonossa. Alkuperäiseen galleriatiedostoon ei kirjoiteta. */
class LocalPhotos(private val context: Context,private val store: InventoryStore) {
    private val protected = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun protect(photo: String) { if (photo.isNotBlank()) protected.add(photo) }
    fun release(photo: String) { protected.remove(photo) }
    /** Vain tietokannan jonottamat, käyttämättömät oman photos-kansion kuvat poistetaan. */
    fun cleanPending() {
        val photoRoot = File(context.filesDir,"photos").canonicalFile
        store.pendingPhotoDeletions().forEach { photo ->
            runCatching {
                if (photo in protected) return@runCatching
                if (!store.photoInUse(photo)) {
                    val uri = Uri.parse(photo)
                    if (uri.scheme == "content" && uri.authority == "${context.packageName}.photos" && uri.pathSegments.size == 2 && uri.pathSegments[0] in setOf("photos","captures")) {
                        val root = if (uri.pathSegments[0] == "photos") photoRoot else File(context.cacheDir,"camera-captures").canonicalFile
                        val file = File(root,uri.pathSegments[1]).canonicalFile
                        check(file.parentFile == root) { "Kuva ei ole sovelluksen kuvakansiossa" }
                        check(!file.exists() || file.delete()) { "Kuvan poistoa yritetään myöhemmin" }
                    }
                }
                if (!store.photoInUse(photo)) store.discardImportedPhoto(photo)
                store.finishPhotoDeletion(photo)
            } // Epäonnistunut poisto jää jonoon seuraavaa käyttökertaa varten.
        }
    }
    fun copyPhoto(source: String,compressCamera: Boolean = false): String {
        store.photoCopy(source)?.let { return it }
        val uri = Uri.parse(source)
        require(uri.scheme == "content") { "Valitse kuvatiedosto" }
        if (!compressCamera && uri.authority == "${context.packageName}.photos") return source
        val folder = File(context.filesDir,"photos").apply { check(isDirectory || mkdirs()) { "Kuvakansiota ei voitu luoda" } }
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder,info,_ ->
            val ratio = minOf(1f,1600f/maxOf(info.size.width,info.size.height))
            decoder.setTargetSize(maxOf(1,(info.size.width*ratio).toInt()),maxOf(1,(info.size.height*ratio).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        val id = UUID.randomUUID().toString()
        val temporary = File(folder,"$id.tmp")
        val saved = File(folder,"kopio-$id.jpg")
        var flattened: Bitmap? = null
        try {
            val jpeg = if (bitmap.hasAlpha()) {
                Bitmap.createBitmap(bitmap.width,bitmap.height,Bitmap.Config.ARGB_8888).also {
                    flattened = it
                    Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(bitmap,0f,0f,null) }
                }
            } else bitmap
            temporary.outputStream().use { check(jpeg.compress(Bitmap.CompressFormat.JPEG,70,it)) { "Kuvan pakkaus epäonnistui" } }
            check(temporary.renameTo(saved)) { "Kuvan tallennus epäonnistui" }
            val copy = FileProvider.getUriForFile(context,"${context.packageName}.photos",saved).toString()
            store.rememberPhotoCopy(source,copy)
            return copy
        } catch (error: Exception) {
            saved.delete(); throw error
        } finally {
            temporary.delete(); flattened?.recycle(); bitmap.recycle()
        }
    }
}
