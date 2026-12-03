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

class ItemLifecycleTest {
    @Test fun moveAndLastReferenceCleanupPreserveSharedPhotos() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = "lifecycle-test-${UUID.randomUUID()}.db"
        var store = InventoryStore(context,database)
        val folder = File(context.filesDir,"photos").apply { mkdirs() }
        val source = File(folder,"lifecycle-source-${UUID.randomUUID()}.png")
        val created = mutableListOf<Uri>()
        fun readable(photo: String) = runCatching { context.contentResolver.openInputStream(Uri.parse(photo))!!.use { it.read() >= 0 } }.getOrDefault(false)
        try {
            val bitmap = Bitmap.createBitmap(64,48,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            try { source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) } } finally { bitmap.recycle() }
            val sourceUri = FileProvider.getUriForFile(context,"${context.packageName}.photos",source).toString()
            val photos = LocalPhotos(context,store)
            val photo = photos.copyPhoto(sourceUri,compressCamera=true)
            created.add(Uri.parse(photo))
            val a = Box("a","Alku","Kellari","","")
            val b = Box("b","Kohde","Autotalli",photo,"")
            store.saveBox(a); store.saveBox(b); store.attach(a.id,listOf(photo))
            val item = store.snapshot().contents(a.id).single().copy(name="Testitavara",description="Selite",tags="Hanskat")
            store.saveItem(item)
            store.moveItem(item.id,a.id,b.id); photos.cleanPending()
            assertTrue(store.snapshot().contents(a.id).isEmpty())
            assertEquals(item,store.snapshot().contents(b.id).single())
            assertEquals("Autotalli",store.snapshot().search("hanskat").single().box.location)
            assertTrue(readable(photo))
            // Virheellinen kohde ei saa irrottaa tavaraa tai poistaa kuvaa.
            assertTrue(runCatching { store.moveItem(item.id,b.id,"missing") }.isFailure)
            assertEquals(item,store.snapshot().contents(b.id).single())
            store.attach(a.id,listOf(photo))
            store.detach(b.id,item.id); photos.cleanPending()
            assertEquals(item,store.snapshot().contents(a.id).single()); assertTrue(readable(photo))
            // Siirto jo samaa tavaraa sisältävään kohteeseen ei luo kaksoisliitosta.
            store.attach(b.id,listOf(photo)); store.moveItem(item.id,b.id,a.id)
            assertEquals(1,store.snapshot().contents(a.id).size)
            store.detach(a.id,item.id); photos.cleanPending()
            assertFalse(store.snapshot().items.containsKey(item.id))
            assertTrue(readable(photo)) // Laatikon b kansikuva suojaa kuvakopiota.
            store.saveBox(b.copy(photo="")); photos.cleanPending()
            assertFalse(readable(photo)); assertNull(store.photoCopy(sourceUri)); assertTrue(source.exists())
            // Uudelleenvalinta tekee elävän kopion, eikä palauta poistetun kuvan URI:a.
            val nextPhoto = photos.copyPhoto(sourceUri,compressCamera=true)
            created.add(Uri.parse(nextPhoto))
            assertNotEquals(photo,nextPhoto)
            val c = Box("c","Poistettava","Hylly",nextPhoto,"")
            store.saveBox(c); store.attach(c.id,listOf(nextPhoto))
            store.deleteBox(c.id)
            assertTrue(store.snapshot().items.isEmpty())
            // Tietokannan uudelleenavaus säilyttää odottavan siivouksen.
            store.close(); store = InventoryStore(context,database)
            LocalPhotos(context,store).cleanPending()
            assertFalse(readable(nextPhoto)); assertTrue(store.pendingPhotoDeletions().isEmpty()); assertTrue(source.exists())
        } finally {
            created.forEach { context.contentResolver.delete(it,null,null) }
            source.delete(); store.close(); context.deleteDatabase(database)
        }
    }
}
