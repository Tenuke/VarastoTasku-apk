package fi.varastotasku

import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.content.FileProvider
import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.io.File

class PendingDeletionTest {
    @Test fun cancellationAndDelayedDeletionPreserveInventory() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as VarastoApp
        val database = "undo-test-${UUID.randomUUID()}.db"
        val store = InventoryStore(app,database)
        val pending = PendingDeletion(app,store,LocalPhotos(app,store))
        val file = File(File(app.filesDir,"photos").apply { mkdirs() },"undo-test-${UUID.randomUUID()}.jpg")
        val bitmap = Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888)
        try { file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG,70,it) } } finally { bitmap.recycle() }
        val photo = FileProvider.getUriForFile(app,"${app.packageName}.photos",file).toString()
        try {
            store.saveBox(Box("a","Laatikko","Kellari",photo,"Laatikkotunniste"))
            store.attach("a",listOf(photo))
            val item = store.snapshot().contents("a").single().copy(name="Hanskat",tags="Talvi")
            store.saveItem(item)
            instrumentation.runOnMainSync {
                pending.start(PendingDeletion.Target("a",null,"Laatikko"))
                assertTrue(pending.busy)
                assertTrue(pending.cancel())
                assertFalse(pending.busy)
            }
            assertEquals(item,store.snapshot().contents("a").single())
            assertEquals(photo,store.snapshot().boxes.single().photo)
            assertTrue(store.pendingPhotoDeletions().isEmpty())
            assertTrue(file.exists())
            val completed = CountDownLatch(1)
            val listener: () -> Unit = { if (!pending.busy) completed.countDown() }
            instrumentation.runOnMainSync {
                pending.start(PendingDeletion.Target("a",item.id,item.label))
                pending.observe(listener)
                // Näkymän kuuntelijan vaihtuminen ei peruuta eikä aikaista poistoa.
                pending.remove(listener); pending.observe(listener)
            }
            assertEquals(item,store.snapshot().contents("a").single())
            assertTrue(file.exists())
            assertTrue(completed.await(15,TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertNull(pending.takeResult()!!.error)
                pending.remove(listener)
            }
            assertTrue(store.snapshot().items.isEmpty())
            assertEquals(photo,store.snapshot().boxes.single().photo)
            assertTrue(file.exists())
            // Myös laatikon ajastettu poisto käyttää samaa transaktiopolkua.
            val boxCompleted = CountDownLatch(1)
            val boxListener: () -> Unit = { if (!pending.busy) boxCompleted.countDown() }
            instrumentation.runOnMainSync {
                pending.start(PendingDeletion.Target("a",null,"Laatikko"))
                pending.observe(boxListener)
            }
            assertEquals(1,store.snapshot().boxes.size)
            assertTrue(boxCompleted.await(15,TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertNull(pending.takeResult()!!.error)
                pending.remove(boxListener)
            }
            assertTrue(store.snapshot().boxes.isEmpty())
            assertFalse(file.exists())
        } finally {
            instrumentation.runOnMainSync { pending.cancel() }
            store.close(); app.deleteDatabase(database); file.delete()
        }
    }
}
