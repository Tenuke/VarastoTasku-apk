package fi.varastotasku

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class PhotoCopyTest {
    @Test fun compressedCopySurvivesOriginalDeletionAndDatabaseReopen() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val database = "photo-test-${UUID.randomUUID()}.db"
        var store = InventoryStore(context,database)
        var original: Uri? = null
        var copied: Uri? = null
        try {
            val source = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME,"VarastoTasku-keinotekoinen-${UUID.randomUUID()}.png")
                put(MediaStore.Images.Media.MIME_TYPE,"image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/VarastoTasku-testi")
                put(MediaStore.Images.Media.IS_PENDING,1)
            })!!
            original = source
            val bitmap = Bitmap.createBitmap(3200,2000,Bitmap.Config.ARGB_8888)
            val random = java.util.Random(42)
            val row = IntArray(bitmap.width)
            for (y in 0 until bitmap.height) {
                for (x in row.indices) row[x] = Color.rgb(random.nextInt(256),random.nextInt(256),random.nextInt(256))
                bitmap.setPixels(row,0,row.size,0,y,row.size,1)
            }
            try { resolver.openOutputStream(source)!!.use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) } } finally { bitmap.recycle() }
            resolver.update(source,ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) },null,null)
            val photo = LocalPhotos(context,store).copyPhoto(source.toString())
            copied = Uri.parse(photo)
            assertNotEquals(source,copied)
            assertEquals("${context.packageName}.photos",copied.authority)
            assertEquals(photo,LocalPhotos(context,store).copyPhoto(source.toString()))
            assertEquals("image/jpeg",resolver.getType(copied))
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,copied)).also {
                assertEquals(1600,it.width); assertEquals(1000,it.height); it.recycle()
            }
            // PNG-lähteeseen verrataan vain tämän keinotekoisen kuvan tiedostokokoa.
            val sourceSize = resolver.openAssetFileDescriptor(source,"r")!!.use { it.length }
            val copySize = resolver.openAssetFileDescriptor(copied,"r")!!.use { it.length }
            assertTrue("Kopion on pienennyttävä: $copySize / $sourceSize",copySize in 1 until sourceSize)
            val box = Box("test-box","Testilaatikko","Testihylly",photo,"")
            store.saveBox(box); store.attach(box.id,listOf(photo))
            val item = store.snapshot().contents(box.id).single()
            store.saveItem(item.copy(tags="Testitavara"))
            resolver.delete(source,null,null); original = null
            store.close(); store = InventoryStore(context,database)
            val hit = store.snapshot().search("testitavara").single()
            assertEquals(item.id,hit.item?.id); assertEquals("Testihylly",hit.box.location)
            resolver.openInputStream(Uri.parse(hit.item!!.photo))!!.use { assertTrue(it.read() >= 0) }
            assertEquals(photo,LocalPhotos(context,store).copyPhoto(source.toString()))
            val other = box.copy(id="other-box",name="Toinen laatikko")
            store.saveBox(other); store.attach(other.id,listOf(photo))
            store.deleteBox(box.id)
            val remaining = store.snapshot()
            assertFalse(remaining.boxes.any { it.id == box.id })
            assertTrue(remaining.contents(box.id).isEmpty())
            assertEquals(item.id,remaining.contents(other.id).single().id)
            assertEquals("Testitavara",remaining.items[item.id]?.tags)
            resolver.openInputStream(copied)!!.use { assertTrue(it.read() >= 0) }
        } finally {
            original?.let { resolver.delete(it,null,null) }
            copied?.let { resolver.delete(it,null,null) }
            store.close(); context.deleteDatabase(database)
        }
    }
}
