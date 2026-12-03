package fi.varastotasku

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupSummary(val boxes: Int,val items: Int,val photos: Int,val createdAt: String,val fingerprint: String? = null) {
    fun description() = "$boxes laatikkoa, $items tavaraa ja $photos kuvaa"
}
data class PreparedRestore(val directory: File,val inventory: Inventory,val photos: Map<String,File>,val summary: BackupSummary) {
    fun dispose() { directory.deleteRecursively() }
}

/** Siirrettävä JSON + kuvat ZIP-paketissa. Ei raakaa SQLitea tai puhelinkohtaisia URI-lupia. Kutsu IO-jonossa. */
class BackupArchive(private val context: Context,private val store: InventoryStore) {
    private val photoPath = Regex("photos/[0-9]{1,5}\\.(jpg|png|webp|heic|heif|avif|gif|bmp)")
    private val maxPhoto = 64L*1024*1024
    private val maxTotal = 4L*1024*1024*1024
    private val maxManifest = 16L*1024*1024
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun transfer(input: InputStream,output: OutputStream,limit: Long,digest: MessageDigest? = null): Long {
        val buffer = ByteArray(64*1024); var count = 0L
        while (true) {
            val read = input.read(buffer); if (read < 0) return count
            count += read; require(count <= limit) { "Varmuuskopion kokoraja ylittyi" }
            output.write(buffer,0,read); digest?.update(buffer,0,read)
        }
    }
    fun write(file: File): BackupSummary {
        val inventory = store.snapshot()
        val sources = (inventory.boxes.map { it.photo } + inventory.items.values.map { it.photo }).filter { it.isNotBlank() }.distinct()
        require(sources.size <= 20000) { "Varmuuskopiossa on liikaa kuvia" }
        val paths = sources.mapIndexed { index,source ->
            val extension = when(context.contentResolver.getType(Uri.parse(source))) {
                "image/png" -> "png"; "image/webp" -> "webp"; "image/heic" -> "heic"; "image/heif" -> "heif"
                "image/avif" -> "avif"; "image/gif" -> "gif"; "image/bmp" -> "bmp"; else -> "jpg"
            }
            source to "photos/$index.$extension"
        }.toMap()
        val images = JSONArray(); val createdAt = Instant.now().toString()
        val photoHashes = mutableMapOf<String,String>()
        var total = 0L
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.setLevel(6)
                sources.forEach { source ->
                    val path = paths.getValue(source); val digest = MessageDigest.getInstance("SHA-256")
                    zip.putNextEntry(ZipEntry(path))
                    val size = try {
                        context.contentResolver.openInputStream(Uri.parse(source))?.use { transfer(it,zip,minOf(maxPhoto,maxTotal-total),digest) }
                            ?: error("Kuvaa ei voi lukea. Varmuuskopiota ei luotu.")
                    } catch (error: Exception) { throw IllegalStateException("Kaikkia kuvia ei voitu varmuuskopioida. Tarkista, että kuvat ovat käytettävissä.",error) }
                    require(size > 0) { "Kuva on tyhjä" }; total += size; zip.closeEntry()
                    val hash = hex(digest.digest()); photoHashes[source] = hash
                    images.put(JSONObject().put("path",path).put("bytes",size).put("sha256",hash))
                }
                val boxes = JSONArray(); val items = JSONArray(); val links = JSONObject()
                inventory.boxes.forEach { box ->
                    boxes.put(JSONObject().put("id",box.id).put("name",box.name).put("location",box.location).put("photo",paths[box.photo] ?: "").put("tags",box.tags))
                    links.put(box.id,JSONArray(inventory.links[box.id].orEmpty()))
                }
                inventory.items.values.forEach { item ->
                    items.put(JSONObject().put("id",item.id).put("photo",paths.getValue(item.photo)).put("name",item.name).put("description",item.description).put("tags",item.tags))
                }
                val manifest = JSONObject().put("format","VarastoTasku").put("version",1).put("createdAt",createdAt)
                    .put("boxes",boxes).put("items",items).put("links",links).put("photos",images).toString().toByteArray(Charsets.UTF_8)
                require(manifest.size <= maxManifest) { "Varmuuskopion tekstitiedot ovat liian suuret" }
                zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifest); zip.closeEntry()
            }
            file.inputStream().use { inspect(it) }.dispose()
            return BackupSummary(inventory.boxes.size,inventory.items.size,sources.size,createdAt,
                InventoryFingerprint.calculate(inventory,photoHashes::getValue))
        } catch(error: Exception) { file.delete(); throw error }
    }
    fun inspect(input: InputStream): PreparedRestore {
        val directory = File(context.cacheDir,"restore-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val files = linkedMapOf<String,File>(); val hashes = linkedMapOf<String,String>(); val sizes = linkedMapOf<String,Long>()
        val seen = hashSetOf<String>(); var manifest: String? = null; var total = 0L
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && seen.add(entry.name)) { "Varmuuskopion tiedostoluettelo on virheellinen" }
                    require(seen.size <= 20001) { "Varmuuskopiossa on liikaa tiedostoja" }
                    if (entry.name == "manifest.json") {
                        val output = java.io.ByteArrayOutputStream()
                        transfer(zip,output,maxManifest); manifest = output.toString(Charsets.UTF_8.name())
                    } else {
                        require(photoPath.matches(entry.name)) { "Varmuuskopiossa on tuntematon tiedosto" }
                        // ZIP-nimiä ei käytetä tiedostopolkuina: hakemistosta ei voi poistua.
                        val file = File(directory,"image-${files.size}"); val digest = MessageDigest.getInstance("SHA-256")
                        val size = file.outputStream().use { output ->
                            val count = transfer(zip,output,minOf(maxPhoto,maxTotal-total),digest); output.fd.sync(); count
                        }
                        require(size > 0) { "Varmuuskopiossa on tyhjä kuva" }
                        total += size; files[entry.name] = file; hashes[entry.name] = hex(digest.digest()); sizes[entry.name] = size
                    }
                    zip.closeEntry() // Myös ZIPin CRC tarkistetaan.
                }
            }
            val root = JSONObject(manifest ?: error("Tämä ei ole VarastoTaskun varmuuskopio"))
            require(root.getString("format") == "VarastoTasku" && root.getInt("version") == 1) { "Varmuuskopion versiota ei tueta" }
            val createdAt = root.getString("createdAt")
            require(createdAt.length <= 64 && Instant.parse(createdAt).atOffset(java.time.ZoneOffset.UTC).year in 1970..9999) { "Varmuuskopion päiväys on virheellinen" }
            val photos = root.getJSONArray("photos"); val expected = hashSetOf<String>()
            require(photos.length() == files.size) { "Varmuuskopion kuvia puuttuu" }
            for (i in 0 until photos.length()) {
                val photo = photos.getJSONObject(i); val path = photo.getString("path")
                require(expected.add(path) && hashes[path] == photo.getString("sha256") && sizes[path] == photo.getLong("bytes")) { "Varmuuskopion kuva on vioittunut" }
                // Purku pieneksi esikatseluksi varmistaa, että kuvat voi todella avata.
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(files.getValue(path))) { decoder,info,_ ->
                    require(info.size.width.toLong()*info.size.height <= 100_000_000L) { "Varmuuskopiossa on liian suuri kuva" }
                    val ratio = minOf(1f,64f/maxOf(info.size.width,info.size.height))
                    decoder.setTargetSize(maxOf(1,(info.size.width*ratio).toInt()),maxOf(1,(info.size.height*ratio).toInt()))
                    decoder.setOnPartialImageListener { false }
                }.recycle()
            }
            fun text(row: JSONObject,name: String): String = row.getString(name).also { require(it.length <= 200000) { "Varmuuskopion teksti on liian pitkä" } }
            fun id(row: JSONObject) = text(row,"id").also { require(it.isNotBlank() && it.length <= 200) { "Virheellinen sisäinen tunniste" } }
            fun photo(row: JSONObject,optional: Boolean = false) = text(row,"photo").also { require((optional && it.isEmpty()) || it in files) { "Kuvan viite puuttuu" } }
            val boxRows = root.getJSONArray("boxes"); val itemRows = root.getJSONArray("items")
            require(boxRows.length() <= 100000 && itemRows.length() <= 100000) { "Liikaa varastotietoja" }
            val boxes = (0 until boxRows.length()).map { index -> boxRows.getJSONObject(index).let { row ->
                Box(id(row),text(row,"name").also { require(it.isNotBlank()) },text(row,"location"),photo(row,true),text(row,"tags"))
            } }
            val items = (0 until itemRows.length()).map { index -> itemRows.getJSONObject(index).let { row ->
                Item(id(row),photo(row),text(row,"name"),text(row,"description"),text(row,"tags"))
            } }
            require(boxes.map { it.id }.distinct().size == boxes.size && items.map { it.id }.distinct().size == items.size && items.map { it.photo }.distinct().size == items.size) { "Varmuuskopiossa on päällekkäisiä tunnisteita" }
            val itemIds = items.map { it.id }.toSet(); val boxIds = boxes.map { it.id }.toSet()
            val linkRows = root.getJSONObject("links"); val links = linkedMapOf<String,List<String>>(); var linkCount = 0
            linkRows.keys().forEach { box ->
                require(box in boxIds) { "Laatikon viite puuttuu" }
                val rows = linkRows.getJSONArray(box); linkCount += rows.length(); require(linkCount <= 1000000) { "Liikaa tavaraliitoksia" }
                val ids = (0 until rows.length()).map { rows.getString(it).also { id -> require(id in itemIds) { "Tavaran viite puuttuu" } } }
                require(ids.distinct().size == ids.size) { "Päällekkäinen tavaraliitos" }; links[box] = ids
            }
            val usedPhotos = (boxes.map { it.photo }+items.map { it.photo }).filter { it.isNotBlank() }.toSet()
            require(usedPhotos == files.keys) { "Varmuuskopion kuvaliitokset ovat virheelliset" }
            return PreparedRestore(directory,Inventory(boxes,items.associateBy { it.id },links),files,BackupSummary(boxes.size,items.size,files.size,createdAt))
        } catch(error: Exception) { directory.deleteRecursively(); throw error }
    }
    fun restore(prepared: PreparedRestore) {
        val folder = File(context.filesDir,"photos").apply { check(isDirectory || mkdirs()) }
        val created = mutableListOf<File>(); var committed = false
        try {
            val mapped = prepared.photos.mapValues { (path,source) ->
                val file = File(folder,"palautus-${UUID.randomUUID()}.${path.substringAfterLast('.')}"); created.add(file)
                source.inputStream().use { input -> file.outputStream().use { output -> input.copyTo(output); output.fd.sync() } }
                FileProvider.getUriForFile(context,"${context.packageName}.photos",file).toString()
            }
            fun photo(path: String) = if (path.isEmpty()) "" else mapped.getValue(path)
            val data = prepared.inventory
            val replacement = data.copy(boxes=data.boxes.map { it.copy(photo=photo(it.photo)) },items=data.items.mapValues { (_,item) -> item.copy(photo=photo(item.photo)) })
            store.replaceInventory(replacement); committed = true
            runCatching { LocalPhotos(context,store).cleanPending() }
        } finally {
            if (!committed) created.forEach { it.delete() }
            runCatching { prepared.dispose() }
        }
    }
}
