package fi.varastotasku

import android.content.Context
import android.os.Looper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.io.File
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33],manifest=Config.NONE,application=VarastoApp::class)
class AndroidLocalTest {
    @Test fun textPreviewUsesTemporaryFileAndOnlyGrantsReadAccess() {
        val inventory = Inventory(listOf(Box("a","Laatikko Ä","Kellari","content://missing/photo","")),emptyMap(),emptyMap())
        val file = ListPreview.createFile(app,inventory,listOf("a"),true,asText=true)
        val folder = requireNotNull(file.parentFile)
        try {
            assertEquals(InventoryText.create(inventory,listOf("a")),file.readText(Charsets.UTF_8))
            assertEquals(File(app.cacheDir,"list-previews").canonicalFile,folder.canonicalFile)
            assertTrue(file.name.endsWith(".txt"))
            val before = folder.listFiles().orEmpty().map { it.name }.toSet()
            assertTrue(runCatching { ListPreview.createFile(app,inventory,emptyList(),false,true) }.isFailure)
            assertEquals(before,folder.listFiles().orEmpty().map { it.name }.toSet())
            val uri = Uri.parse("content://test-preview/previews/luettelo.txt")
            val intent = ListPreview.intent(uri,"text/plain")
            assertEquals(android.content.Intent.ACTION_VIEW,intent.action)
            assertEquals(uri,intent.data); assertEquals("text/plain",intent.type)
            assertEquals(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,intent.flags)
            assertEquals(uri,intent.clipData!!.getItemAt(0).uri)
        } finally { file.delete() }
    }
    @Test fun txtExportWritesUtf8AndPreservesInventoryOnDestinationFailure() {
        app.store.saveBox(Box("a","Laatikko Ä","Kellari","content://missing/cover","Talvi"))
        app.store.attach("a",listOf("content://missing/item"))
        val before = app.store.snapshot()
        val jobs = app.pdf
        fun finish() { app.io.submit {}.get(10,TimeUnit.SECONDS); shadowOf(Looper.getMainLooper()).idle() }
        val uri = Uri.parse("content://test-output/success")
        val output = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStreamSupplier(uri) { output }
        jobs.export(uri,listOf("a"),true,asText=true); finish()
        assertEquals(InventoryText.create(before,listOf("a")),output.toString("UTF-8"))
        assertEquals("TXT-luettelo tallennettu.",jobs.message)
        val bad = Uri.parse("content://test-output/failure")
        shadowOf(app.contentResolver).registerOutputStreamSupplier(bad) { throw FileNotFoundException("Testin kirjoitusvirhe") }
        jobs.export(bad,listOf("a"),false,asText=true); finish()
        assertTrue(jobs.message.contains("epäonnistui")); assertFalse(jobs.busy)
        assertEquals(before,app.store.snapshot())
        assertFalse(app.cacheDir.listFiles().orEmpty().any { it.name.startsWith("sisaltoluettelo-") })
    }
    private val app get() = RuntimeEnvironment.getApplication() as VarastoApp
    private fun withStore(work: (InventoryStore) -> Unit) {
        val name = "local-${UUID.randomUUID()}.db"
        val store = InventoryStore(app,name)
        try { work(store) } finally { store.close(); app.deleteDatabase(name) }
    }
    private fun seed(store: InventoryStore): List<Item> {
        store.saveBox(Box("a","Alku","Kellari","content://test/one","Laatikko"))
        store.saveBox(Box("b","Kohde","Ullakko","",""))
        store.attach("a",listOf("content://test/one","content://test/two","content://test/three"))
        return store.snapshot().contents("a").mapIndexed { n,item ->
            item.copy(name="Tavara $n",description="Ääkköset",tags="Tunniste $n").also(store::saveItem)
        }
    }
    @Test fun batchMoveAndDetachRollbackAsAWhole() = withStore { store ->
        val items = seed(store)
        store.attachExisting("b",items[0].id)
        val before = store.snapshot()
        assertTrue(runCatching { store.moveItems(listOf(items[1].id,"missing"),"a","b") }.isFailure)
        assertEquals(before,store.snapshot())
        assertTrue(runCatching { store.moveItems(items.map { it.id },"a","missing") }.isFailure)
        assertEquals(before,store.snapshot())
        assertTrue(runCatching { store.detachItems("a",listOf(items[1].id,"missing")) }.isFailure)
        assertEquals(before,store.snapshot())
        assertTrue(store.pendingPhotoDeletions().isEmpty())
        store.moveItems(items.take(2).map { it.id },"a","b")
        assertEquals(items.take(2),store.snapshot().contents("b"))
        assertEquals(listOf(items[2]),store.snapshot().contents("a"))
        assertTrue(store.pendingPhotoDeletions().isEmpty())
        store.detachItems("b",items.take(2).map { it.id })
        assertEquals(listOf(items[2]),store.snapshot().items.values.toList())
        assertFalse(store.pendingPhotoDeletions().contains(items[0].photo)) // Kansikuva.
        assertTrue(store.pendingPhotoDeletions().contains(items[1].photo))
    }
    @Test fun existingAttachmentKeepsIdentityOtherLinksAndOriginalPosition() = withStore { store ->
        val items = seed(store)
        store.attachExisting("b",items[0].id)
        store.attachExisting("b",items[1].id)
        store.attachExisting("b",items[0].id)
        assertEquals(items.take(2),store.snapshot().contents("b"))
        assertEquals(items,store.snapshot().contents("a"))
        assertEquals(3,store.snapshot().items.size)
        val before = store.snapshot()
        assertTrue(runCatching { store.attachExisting("missing",items[0].id) }.isFailure)
        assertTrue(runCatching { store.attachExisting("b","missing") }.isFailure)
        assertEquals(before,store.snapshot())
        store.saveItem(items[0].copy(tags="Päivitetty"))
        assertEquals("Päivitetty",store.snapshot().contents("b").first().tags)
        assertEquals("Päivitetty",store.snapshot().contents("a").first().tags)
        store.detachItems("a",items.take(2).map { it.id })
        assertEquals(items[0].id,store.snapshot().contents("b").first().id)
        assertTrue(store.pendingPhotoDeletions().isEmpty())
    }
    @Test fun cancellationAtNineSecondsAndGroupCommitAtTenSeconds() = withStore { store ->
        val items = seed(store)
        val before = store.snapshot()
        val deletion = PendingDeletion(app,store,LocalPhotos(app,store))
        deletion.start(PendingDeletion.Target("a",null,"Laatikko"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9))
        assertTrue(deletion.cancel())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(before,store.snapshot())
        deletion.start(PendingDeletion.Target("a",null,"Joukko",items.take(2).map { it.id }))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9))
        assertEquals(before,store.snapshot())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertFalse(deletion.cancel())
        app.io.submit {}.get(10,TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(deletion.busy)
        assertNull(deletion.takeResult()!!.error)
        assertEquals(listOf(items[2]),store.snapshot().contents("a"))
        assertEquals(1,store.snapshot().boxes.count { it.id == "a" })
    }
    @Test fun immediateDeletionRunsOnceAndCancelsTheTimer() = withStore { store ->
        val items = seed(store)
        val deletion = PendingDeletion(app,store,LocalPhotos(app,store))
        deletion.start(PendingDeletion.Target("a",null,"Joukko",items.take(2).map { it.id }))
        assertTrue(deletion.commitNow())
        assertTrue(deletion.committing)
        assertFalse(deletion.commitNow())
        assertFalse(deletion.cancel())
        app.io.submit {}.get(10,TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(deletion.takeResult()!!.error)
        assertEquals(listOf(items[2]),store.snapshot().contents("a"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11))
        app.io.submit {}.get(10,TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(deletion.takeResult())
        assertFalse(deletion.busy)
        deletion.start(PendingDeletion.Target("a",null,"Laatikko"))
        assertTrue(deletion.cancel())
        assertFalse(deletion.commitNow())
        assertEquals(2,store.snapshot().boxes.size)
    }
    @Test fun backupHistorySeparatesSavedAndPreparedAndSurvivesReopening() {
        app.getSharedPreferences("backup-history",Context.MODE_PRIVATE).edit().clear().commit()
        val history = BackupHistory(app)
        assertNull(history.savedAt); assertNull(history.savedFingerprint)
        val saved = BackupSummary(1,2,3,"2026-11-30T10:00:00Z","saved-content")
        val prepared = saved.copy(createdAt="2026-11-30T11:00:00Z",fingerprint="prepared-content")
        history.recordSaved(saved); history.recordPrepared(prepared)
        val reopened = BackupHistory(app)
        assertEquals(saved.createdAt,reopened.savedAt); assertEquals(saved.fingerprint,reopened.savedFingerprint)
        assertEquals(prepared.createdAt,reopened.preparedAt); assertEquals(prepared.fingerprint,reopened.preparedFingerprint)
        app.getSharedPreferences("backup-history",Context.MODE_PRIVATE).edit().remove("saved-fingerprint").commit()
        assertNull(BackupHistory(app).savedFingerprint)
        assertTrue(InventoryFingerprint.status("current",BackupHistory(app).savedFingerprint,true).contains("ei tunneta"))
        assertEquals(prepared.fingerprint,BackupHistory(app).preparedFingerprint)
    }
    @Test fun failedGroupDeletionPreservesInventoryAndBoxDeletionCanFollow() = withStore { store ->
        val items = seed(store)
        val before = store.snapshot()
        val deletion = PendingDeletion(app,store,LocalPhotos(app,store))
        deletion.start(PendingDeletion.Target("a",null,"Virheellinen joukko",listOf(items[0].id,"missing")))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        app.io.submit {}.get(10,TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(deletion.takeResult()!!.error)
        assertFalse(deletion.busy)
        assertEquals(before,store.snapshot())
        assertTrue(store.pendingPhotoDeletions().isEmpty())
        deletion.start(PendingDeletion.Target("a",null,"Laatikko"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        app.io.submit {}.get(10,TimeUnit.SECONDS)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(deletion.takeResult()!!.error)
        assertEquals(listOf("b"),store.snapshot().boxes.map { it.id })
        assertTrue(store.snapshot().items.isEmpty())
    }
    @Test fun cancelledGroupKeepsOwnFileAndCoverProtectsItUntilLastUse() = withStore { store ->
        val file = File(File(app.filesDir,"photos").apply { mkdirs() },"local-cleanup-${UUID.randomUUID()}.jpg")
        file.writeBytes(byteArrayOf(1,2,3)) // Keinotekoinen tiedosto; siivous ei dekoodaa kuvaa.
        try {
            val photo = "content://${app.packageName}.photos/photos/${file.name}"
            val box = Box("a","Laatikko","Kellari",photo,"")
            store.saveBox(box); store.saveBox(Box("b","Toinen","","",""))
            store.attach("a",listOf(photo))
            val item = store.snapshot().contents("a").single()
            store.attachExisting("b",item.id)
            val photos = LocalPhotos(app,store)
            val deletion = PendingDeletion(app,store,photos)
            deletion.start(PendingDeletion.Target("a",null,"Joukko",listOf(item.id)))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9))
            photos.cleanPending(); assertTrue(file.exists())
            assertTrue(deletion.cancel())
            assertEquals(item,store.snapshot().contents("a").single())
            store.detachItems("a",listOf(item.id)); photos.cleanPending()
            assertEquals(item,store.snapshot().contents("b").single()); assertTrue(file.exists())
            store.detachItems("b",listOf(item.id)); photos.cleanPending()
            assertTrue(store.snapshot().items.isEmpty()); assertTrue(file.exists())
            store.saveBox(box.copy(photo="")); photos.cleanPending()
            assertFalse(file.exists())
            assertTrue(store.pendingPhotoDeletions().isEmpty())
        } finally { file.delete() }
    }
}
