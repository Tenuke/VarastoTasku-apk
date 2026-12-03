package fi.varastotasku

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class BackupTest {
    @Test fun outgoingBackupCanBeOpenedThroughFileProvider() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = "outgoing-test-${UUID.randomUUID()}.db"
        val store = InventoryStore(context,database)
        var outgoing: OutgoingBackup? = null
        try {
            store.saveBox(Box("test","Testilaatikko","Muistikorttikoe","","Tunniste"))
            outgoing = BackupTransfer(context,store).prepare()
            assertEquals("application/zip",context.contentResolver.getType(outgoing.uri))
            val checked = context.contentResolver.openInputStream(outgoing.uri)!!.use { BackupArchive(context,store).inspect(it) }
            try {
                val expected = store.snapshot()
                assertEquals(expected.boxes,checked.inventory.boxes)
                assertEquals(expected.items,checked.inventory.items)
                expected.boxes.forEach { assertEquals(expected.contents(it.id),checked.inventory.contents(it.id)) }
                assertEquals(1,checked.summary.boxes)
            } finally { checked.dispose() }
        } finally {
            outgoing?.let { context.contentResolver.delete(it.uri,null,null) }
            store.close(); context.deleteDatabase(database)
        }
    }
    @Test fun fullRoundTripAndRejectedRestoreKeepExistingDataSafe() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val sourceDb = "backup-source-$id.db"; val targetDb = "backup-target-$id.db"
        val sourceStore = InventoryStore(context,sourceDb); val targetStore = InventoryStore(context,targetDb)
        val originals = mutableListOf<File>(); val restored = mutableSetOf<String>()
        val zip = File(context.cacheDir,"backup-test-$id.zip"); val corrupt = File(context.cacheDir,"backup-corrupt-$id.zip")
        fun fixture(color: Int): String {
            val file = File(File(context.filesDir,"photos").apply { mkdirs() },"backup-fixture-${UUID.randomUUID()}.jpg")
            originals.add(file)
            val image = Bitmap.createBitmap(80,60,Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            try { file.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.JPEG,70,it)) } } finally { image.recycle() }
            return FileProvider.getUriForFile(context,"${context.packageName}.photos",file).toString()
        }
        fun readable(photo: String) = context.contentResolver.openInputStream(Uri.parse(photo))!!.use { it.read() >= 0 }
        try {
            val first = fixture(Color.GREEN); val second = fixture(Color.BLUE); val old = fixture(Color.RED)
            val a = Box("a","Laatikko ä","Kellarivarasto",first,"Laatikon tunniste")
            val b = Box("b","Laatikko 2","Ylähylly","","")
            sourceStore.saveBox(a); sourceStore.saveBox(b)
            sourceStore.attach(a.id,listOf(first,second)); sourceStore.attach(b.id,listOf(first))
            val item = sourceStore.snapshot().contents(a.id).first()
            sourceStore.saveItem(item.copy(name="Hanskat",description="Lämpimät",tags="Talvihanskat\nKäyttö"))
            val expected = sourceStore.snapshot()
            val sourceArchive = BackupArchive(context,sourceStore)
            val summary = sourceArchive.write(zip)
            assertEquals(2,summary.boxes); assertEquals(2,summary.items); assertEquals(2,summary.photos)
            ZipFile(zip).use { assertNotNull(it.getEntry("manifest.json")); assertEquals(3,it.size()) }
            val sentinel = Box("sentinel","Nykyinen varasto","Autotalli",old,"")
            targetStore.saveBox(sentinel); targetStore.attach(sentinel.id,listOf(old))
            val before = targetStore.snapshot()
            val targetArchive = BackupArchive(context,targetStore)
            val prepared = zip.inputStream().use { targetArchive.inspect(it) }
            assertEquals(before,targetStore.snapshot()) // Pelkkä valinta ja tarkistus ei korvaa tietoja.
            targetArchive.restore(prepared)
            val actual = targetStore.snapshot()
            actual.boxes.map { it.photo }.filter { it.isNotBlank() }.forEach(restored::add)
            actual.items.values.map { it.photo }.forEach(restored::add)
            assertEquals(expected.boxes.map { it.id },actual.boxes.map { it.id })
            assertEquals(expected.links,actual.links)
            expected.boxes.forEach { box -> assertEquals(box.copy(photo=actual.boxes.single { it.id == box.id }.photo),actual.boxes.single { it.id == box.id }) }
            expected.items.forEach { (key,value) -> assertEquals(value.copy(photo=actual.items.getValue(key).photo),actual.items[key]) }
            assertNotEquals(first,actual.items.getValue(item.id).photo)
            assertEquals(actual.boxes.single { it.id == a.id }.photo,actual.items.getValue(item.id).photo)
            assertEquals(2,actual.search("talvihanskat").size)
            restored.forEach { assertTrue(readable(it)) }
            assertFalse(originals.last().exists()) // Korvatun testivaraston vanha kuva siivottiin.
            assertTrue(originals.first().exists()) // Lähdevarastoa ei muutettu.
            // ZIPin CRC on kunnossa, mutta kuvan SHA ei: paketti hylätään ennen korvaamista.
            ZipFile(zip).use { source -> ZipOutputStream(corrupt.outputStream()).use { out ->
                var changed = false
                source.entries().asSequence().forEach { entry ->
                    val bytes = source.getInputStream(entry).use { it.readBytes() }
                    if (!changed && entry.name.startsWith("photos/")) { bytes[0] = (bytes[0].toInt() xor 1).toByte(); changed = true }
                    out.putNextEntry(ZipEntry(entry.name)); out.write(bytes); out.closeEntry()
                }
            } }
            assertTrue(runCatching { corrupt.inputStream().use { targetArchive.inspect(it) } }.isFailure)
            assertEquals(actual,targetStore.snapshot()); restored.forEach { assertTrue(readable(it)) }
            // Myös tietokantavaiheen virhe peruu korvauksen kokonaan ja säilyttää vanhat kuvat.
            val retry = zip.inputStream().use { targetArchive.inspect(it) }
            val invalid = retry.copy(inventory=retry.inventory.copy(links=mapOf("missing-box" to listOf(item.id))))
            assertTrue(runCatching { targetArchive.restore(invalid) }.isFailure)
            assertEquals(actual,targetStore.snapshot()); restored.forEach { assertTrue(readable(it)) }
            // Polkuja ei pureta ZIPin antamiin hakemistoihin.
            ZipOutputStream(corrupt.outputStream()).use { it.putNextEntry(ZipEntry("../outside.jpg")); it.write(byteArrayOf(1)); it.closeEntry() }
            assertTrue(runCatching { corrupt.inputStream().use { targetArchive.inspect(it) } }.isFailure)
            assertEquals(actual,targetStore.snapshot())
        } finally {
            restored.forEach { runCatching { context.contentResolver.delete(Uri.parse(it),null,null) } }
            originals.forEach { it.delete() }; zip.delete(); corrupt.delete()
            sourceStore.close(); targetStore.close(); context.deleteDatabase(sourceDb); context.deleteDatabase(targetDb)
        }
    }
}
