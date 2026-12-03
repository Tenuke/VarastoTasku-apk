package fi.varastotasku

import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class ReviewFixesTest {
    @Test fun importResultSurvivesObserverReplacement() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as VarastoApp
        val db = "import-review-${UUID.randomUUID()}.db"
        val store = InventoryStore(app,db)
        val photos = LocalPhotos(app,store)
        val jobs = PhotoImports(app,store,photos)
        val gate = java.util.concurrent.CountDownLatch(1)
        val finished = java.util.concurrent.CountDownLatch(1)
        val folder = File(app.cacheDir,"camera-captures").apply { mkdirs() }
        val input = File(folder,"review-${UUID.randomUUID()}.png")
        val listener: () -> Unit = { if (!jobs.busy && jobs.drafts.containsKey("draft")) finished.countDown() }
        val oldListener: () -> Unit = {}
        var photo: String? = null
        try {
            val image = Bitmap.createBitmap(32,24,Bitmap.Config.ARGB_8888)
            try { input.outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) } }
            finally { image.recycle() }
            val uri = FileProvider.getUriForFile(app,"${app.packageName}.photos",input).toString()
            app.io.execute { check(gate.await(5,java.util.concurrent.TimeUnit.SECONDS)) }
            instrumentation.runOnMainSync {
                jobs.observe(oldListener)
                jobs.start("draft","box",listOf(uri),input)
                assertTrue(jobs.busy)
                jobs.remove(oldListener)
                jobs.observe(listener)
            }
            gate.countDown()
            assertTrue(finished.await(5,java.util.concurrent.TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                val result = jobs.takeResult()!!
                assertNull(result.error)
                photo = result.photo
                assertEquals(photo,jobs.drafts["draft"])
                assertNull(jobs.takeResult())
            }
            app.io.submit { photos.cleanPending() }.get()
            app.contentResolver.openInputStream(android.net.Uri.parse(photo!!))!!.use { assertTrue(it.read() >= 0) }
            instrumentation.runOnMainSync { jobs.releaseDraft("draft") }
            app.io.submit {}.get()
            assertFalse(File(File(app.filesDir,"photos"),android.net.Uri.parse(photo!!).lastPathSegment!!).exists())
        } finally {
            gate.countDown()
            instrumentation.runOnMainSync { jobs.remove(listener); jobs.remove(oldListener); jobs.releaseDraft("draft") }
            app.io.submit {}.get()
            photo?.let { File(File(app.filesDir,"photos"),android.net.Uri.parse(it).lastPathSegment!!).delete() }
            input.delete(); store.close(); app.deleteDatabase(db)
        }
    }

    @Test fun abandonedCopiesRespectDraftProtectionAndSharedUse() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = "review-${UUID.randomUUID()}.db"
        val store = InventoryStore(context,db)
        val photos = LocalPhotos(context,store)
        val source = File(context.cacheDir,"review-${UUID.randomUUID()}.png")
        var copy: File? = null
        try {
            val bitmap = Bitmap.createBitmap(32,24,Bitmap.Config.ARGB_8888)
            try { source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) } }
            finally { bitmap.recycle() }
            // FileProvider exposes only the dedicated camera cache, never all cache files.
            val capture = File(context.cacheDir,"camera-captures").apply { mkdirs() }
            val input = File(capture,source.name)
            source.copyTo(input)
            try {
                val original = FileProvider.getUriForFile(context,"${context.packageName}.photos",input).toString()
                val photo = photos.copyPhoto(original,compressCamera=true)
                copy = File(File(context.filesDir,"photos"),android.net.Uri.parse(photo).lastPathSegment!!)
                photos.protect(photo); photos.cleanPending()
                assertTrue(copy.exists())
                store.saveBox(Box("shared","Kansi","",photo,""))
                photos.release(photo); store.discardImportedPhoto(photo); photos.cleanPending()
                assertTrue(copy.exists())
                store.deleteBox("shared"); photos.cleanPending()
                assertFalse(copy.exists()); assertTrue(input.exists())
                assertNull(store.photoCopy(original))
            } finally { input.delete() }
        } finally {
            copy?.delete(); source.delete(); store.close(); context.deleteDatabase(db)
        }
    }

    @Test fun exportRejectsTextWhichRestoreCannotAccept() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = "review-backup-${UUID.randomUUID()}.db"
        val store = InventoryStore(context,db)
        val zip = File(context.cacheDir,"review-${UUID.randomUUID()}.zip")
        try {
            store.saveBox(Box("box","Laatikko","x".repeat(200001),"",""))
            val before = store.snapshot()
            assertTrue(runCatching { BackupArchive(context,store).write(zip) }.isFailure)
            assertFalse(zip.exists())
            assertEquals(before,store.snapshot())
        } finally { zip.delete(); store.close(); context.deleteDatabase(db) }
    }
}
