package fi.varastotasku

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Canvas
import android.graphics.pdf.PdfDocument
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation
import org.robolectric.util.ReflectionHelpers
import java.io.OutputStream
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.os.ParcelFileDescriptor
import android.graphics.ImageDecoder
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.Shadows.shadowOf
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.util.concurrent.TimeUnit
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],manifest=Config.NONE,application=VarastoApp::class,shadows=[CanvasDocumentShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfRenderLocalTest {
    private fun registerImage(image: File): String {
        val context = RuntimeEnvironment.getApplication()
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "image/png"
            override fun openFile(uri: Uri,mode: String) = ParcelFileDescriptor.open(image,ParcelFileDescriptor.MODE_READ_ONLY)
            override fun query(uri: Uri,projection: Array<out String>?,selection: String?,args: Array<out String>?,sort: String?): Cursor? = null
            override fun insert(uri: Uri,values: ContentValues?): Uri? = null
            override fun delete(uri: Uri,selection: String?,args: Array<out String>?) = 0
            override fun update(uri: Uri,values: ContentValues?,selection: String?,args: Array<out String>?) = 0
        }
        provider.attachInfo(context,ProviderInfo().apply { authority = "local.test.photos" })
        ShadowContentResolver.registerProviderInternal("local.test.photos",provider)
        return "content://local.test.photos/image"
    }
    @Test fun renderAndroidPagesWithLongTextPhotosAndMissingPhotos() {
        val context = RuntimeEnvironment.getApplication()
        val output = File(System.getProperty("varasto.testOutput"),"pdf").apply { mkdirs() }
        val image = File(output,"synthetic.png")
        val bitmap = Bitmap.createBitmap(200,100,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(23,107,89))
        try { image.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } } finally { bitmap.recycle() }
        val photo = registerImage(image)
        val decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,Uri.parse(photo)))
        assertEquals(200,decoded.width); decoded.recycle()
        val items = (1..18).associate { n ->
            "i$n" to Item("i$n",if (n == 2) "content://missing/photo" else photo,"Tavara $n - Ääkköset","Pitkä selite: "+"villaiset talvihanskat, koko perheelle. ".repeat(if (n == 3) 150 else 2),"Talvi\nVaatteet")
        }
        val inventory = Inventory(listOf(
            Box("a","Laatikko Ä - talvivarusteet","Kellarivarasto",photo,"Talvi"),
            Box("b","Tyhjä laatikko","","","")
        ),items,mapOf("a" to items.keys.toList()))
        for (images in listOf(false,true)) {
            CanvasDocumentShadow.output = File(output,if (images) "with-images" else "text-only").apply { mkdirs() }
            CanvasDocumentShadow.output.listFiles()?.filter { it.name.matches(Regex("page-[0-9]+\\.png")) }?.forEach { it.delete() }
            CanvasDocumentShadow.pages = 0
            val file = File(output,"render-target.tmp")
            InventoryPdf(context).write(file,inventory,listOf("a","b"),images)
            assertTrue(CanvasDocumentShadow.pages >= 3)
            assertTrue(File(CanvasDocumentShadow.output,"page-1.png").length() > 100)
            file.delete()
        }
        val missing = inventory.copy(boxes=inventory.boxes.map { it.copy(photo="content://missing/cover") },
            items=items.mapValues { (_,item) -> item.copy(photo="content://missing/item") })
        CanvasDocumentShadow.output = File(output,"text-with-missing-images").apply { mkdirs() }
        CanvasDocumentShadow.output.listFiles()?.filter { it.name.matches(Regex("page-[0-9]+\\.png")) }?.forEach { it.delete() }
        CanvasDocumentShadow.pages = 0
        val target = File(output,"render-target.tmp")
        InventoryPdf(context).write(target,missing,listOf("a"),false)
        target.delete()
    }
    @Test fun backupFingerprintMatchesWrittenContentAndRejectedExportKeepsHistory() {
        val context = RuntimeEnvironment.getApplication()
        val database = "backup-local.db"
        val store = InventoryStore(context,database)
        val output = File(System.getProperty("varasto.testOutput"),"backup").apply { mkdirs() }
        val image = File(output,"synthetic.png")
        val bitmap = Bitmap.createBitmap(20,20,Bitmap.Config.ARGB_8888)
        try { image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) } } finally { bitmap.recycle() }
        try {
            val uri = registerImage(image)
            // Tavaravalinta vaatii content-URI:n; tässä testissä riittää kuvallinen laatikko.
            store.saveBox(Box("a","Ääkköset","Kellari",uri,"Talvi"))
            val archive = BackupArchive(context,store)
            val file = File(output,"backup.zip")
            val summary = archive.write(file)
            val hash = MessageDigest.getInstance("SHA-256").digest(image.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
            assertEquals(InventoryFingerprint.calculate(store.snapshot()) { hash },summary.fingerprint)
            val prepared = file.inputStream().use { archive.inspect(it) }
            try {
                assertEquals("Ääkköset",prepared.inventory.boxes.single().name)
                assertEquals(summary.fingerprint,InventoryFingerprint.calculate(prepared.inventory) { hash })
            } finally { prepared.dispose() }
            val history = BackupHistory(context)
            history.recordSaved(summary)
            val before = store.snapshot()
            store.saveBox(before.boxes.single().copy(photo="content://missing/photo"))
            assertTrue(runCatching { archive.write(File(output,"failed.zip")) }.isFailure)
            assertEquals(summary.fingerprint,BackupHistory(context).savedFingerprint)
            assertEquals("content://missing/photo",store.snapshot().boxes.single().photo)
            assertFalse(File(output,"failed.zip").exists())
        } finally { store.close(); context.deleteDatabase(database) }
    }
    @Test fun actualBackupJobRecordsOnlySuccessfulDestinationWrite() {
        val app = RuntimeEnvironment.getApplication() as VarastoApp
        app.store.saveBox(Box("a","Laatikko","Kellari","",""))
        val jobs = app.backups
        jobs.history.recordPrepared(BackupSummary(1,0,0,"2026-11-30T12:00:00Z","prepared-only"))
        val destination = Uri.parse("content://local.output/success")
        val output = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStreamSupplier(destination) { output }
        fun finish() {
            app.io.submit {}.get(10,TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            app.io.submit {}.get(10,TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        jobs.export(destination); finish()
        assertTrue(output.size() > 100)
        assertFalse(jobs.busy)
        assertEquals(jobs.currentFingerprint,jobs.history.savedFingerprint)
        assertNotNull(jobs.history.savedAt)
        assertEquals("prepared-only",jobs.history.preparedFingerprint)
        val savedAt = jobs.history.savedAt
        val fingerprint = jobs.history.savedFingerprint
        app.store.saveBox(Box("b","Uusi","Ullakko","",""))
        val failure = Uri.parse("content://local.output/failure")
        shadowOf(app.contentResolver).registerOutputStreamSupplier(failure) { throw FileNotFoundException("Testin kirjoitusvirhe") }
        jobs.export(failure); finish()
        assertTrue(jobs.message.contains("epäonnistui"))
        assertEquals(savedAt,jobs.history.savedAt)
        assertEquals(fingerprint,jobs.history.savedFingerprint)
        assertNotEquals(fingerprint,jobs.currentFingerprint)
        assertEquals(2,app.store.snapshot().boxes.size)
    }
    @Test fun pdfJobHandlesDestinationFailureWithoutChangingInventory() {
        val app = RuntimeEnvironment.getApplication() as VarastoApp
        app.store.saveBox(Box("a","Laatikko","Kellari","content://missing/image",""))
        val before = app.store.snapshot()
        CanvasDocumentShadow.output = File(System.getProperty("varasto.testOutput"),"pdf-job").apply { mkdirs() }
        CanvasDocumentShadow.pages = 0
        val jobs = app.pdf
        fun finish() {
            app.io.submit {}.get(10,TimeUnit.SECONDS)
            shadowOf(Looper.getMainLooper()).idle()
        }
        jobs.load(); finish()
        assertEquals(before,jobs.inventory)
        val good = Uri.parse("content://local.output/pdf-success")
        val output = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStreamSupplier(good) { output }
        jobs.export(good,listOf("a"),false); finish()
        assertTrue(jobs.message.contains("tallennettu"))
        assertEquals("LOCAL-CANVAS-TEST",output.toString("UTF-8"))
        val bad = Uri.parse("content://local.output/pdf-failure")
        shadowOf(app.contentResolver).registerOutputStreamSupplier(bad) { throw FileNotFoundException("Testin kirjoitusvirhe") }
        jobs.export(bad,listOf("a"),false); finish()
        assertTrue(jobs.message.contains("epäonnistui"))
        assertFalse(jobs.busy)
        assertEquals(before,app.store.snapshot())
        assertFalse(app.cacheDir.listFiles().orEmpty().any { it.name.startsWith("sisaltoluettelo-") })
    }
}

/** Robolectric ei toteuta PdfDocumentin natiivia PDF-taustaa. Vain dokumenttisäiliö
 * korvataan; sovelluksen StaticLayout ja Canvas piirtävät oikeasti PNG-sivut. */
@Implements(PdfDocument::class)
class CanvasDocumentShadow {
    companion object {
        var output: File = File(System.getProperty("varasto.testOutput"),"pdf")
        var pages = 0
    }
    private var current: PdfDocument.Page? = null
    private var bitmap: Bitmap? = null
    @Implementation fun __constructor__() {}
    @Implementation fun startPage(info: PdfDocument.PageInfo): PdfDocument.Page {
        check(current == null)
        val image = Bitmap.createBitmap(info.pageWidth,info.pageHeight,Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE); bitmap = image
        return ReflectionHelpers.callConstructor(PdfDocument.Page::class.java,
            ReflectionHelpers.ClassParameter.from(Canvas::class.java,Canvas(image)),
            ReflectionHelpers.ClassParameter.from(PdfDocument.PageInfo::class.java,info)).also { current = it }
    }
    @Implementation fun finishPage(page: PdfDocument.Page) {
        check(current === page)
        var headerInk = 0
        for (y in 15..34) for (x in 36..558) if (bitmap!!.getPixel(x,y) != Color.WHITE) headerInk++
        check(headerInk > 10) { "Sivun ylätunniste puuttuu" }
        pages++
        File(output,"page-$pages.png").outputStream().use { check(bitmap!!.compress(Bitmap.CompressFormat.PNG,100,it)) }
        bitmap!!.recycle(); bitmap = null; current = null
    }
    @Implementation fun writeTo(output: OutputStream) {
        check(current == null)
        output.write("LOCAL-CANVAS-TEST".toByteArray()) // Vain vientiputken testidata, ei oikea PDF.
    }
    @Implementation fun close() { bitmap?.recycle(); bitmap = null; current = null }
}
