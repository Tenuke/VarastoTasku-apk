package fi.varastotasku

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class ExportPhoneTest {
    @Test fun realPdfAndTextExportsPreserveInventory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = "export-phone-${UUID.randomUUID()}.db"
        val store = InventoryStore(context,db)
        val outputs = mutableListOf<File>()
        try {
            store.saveBox(Box("a","Laatikko Ääkköset","Kellari","content://missing/cover","Talvi"))
            store.attach("a",listOf("content://missing/item"))
            val item = store.snapshot().contents("a").single()
            store.saveItem(item.copy(name="Hanskat Ö",description=("Pitkä selite ja ääkköset. ").repeat(400),tags="Talvi"))
            val before = store.snapshot()
            for (photos in listOf(false,true)) {
                val file = File(context.cacheDir,"phone-export-${UUID.randomUUID()}.pdf").also { outputs.add(it) }
                InventoryPdf(context).write(file,before,listOf("a"),photos)
                assertTrue(file.length()>1000)
                ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        assertTrue(renderer.pageCount>1)
                        for (index in 0 until renderer.pageCount) renderer.openPage(index).use { page ->
                            assertEquals(595,page.width); assertEquals(842,page.height)
                            val bitmap = Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888)
                            try {
                                page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                assertTrue((20 until 820 step 4).any { y -> (30 until 565 step 4).any { x -> bitmap.getPixel(x,y) != -1 && bitmap.getPixel(x,y) != 0 } })
                            } finally { bitmap.recycle() }
                        }
                    }
                }
            }
            val txt = ListPreview.createFile(context,before,listOf("a"),false,true).also { outputs.add(it) }
            assertEquals(InventoryText.create(before,listOf("a")),txt.readText(Charsets.UTF_8))
            assertTrue(txt.readText().contains("Ääkköset"))
            assertEquals(before,store.snapshot())
        } finally { outputs.forEach { it.delete() }; store.close(); context.deleteDatabase(db) }
    }
}
