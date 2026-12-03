package fi.varastotasku

import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.Bundle
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class RemainingPhoneChecksTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun field(activity: MainActivity,name: String) = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }
    private fun call(activity: MainActivity,name: String) = MainActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(activity)

    @Test fun realActivityRecreationAndExternalCancellationPreserveDraft() {
        val app = instrumentation.targetContext.applicationContext as VarastoApp
        val db = "remaining-ui-${UUID.randomUUID()}.db"
        val store = InventoryStore(app,db)
        val photos = LocalPhotos(app,store)
        val imports = PhotoImports(app,store,photos)
        val delegates = listOf("store","localPhotos","imports","backups").associate { name ->
            val member = VarastoApp::class.java.getDeclaredField(name + "$" + "delegate").apply { isAccessible = true }
            member to member.get(app)
        }
        var activity: MainActivity? = null
        val gate = CountDownLatch(1)
        val input = File(File(app.cacheDir,"camera-captures").apply { mkdirs() },"remaining-${UUID.randomUUID()}.png")
        fun drain() { app.io.submit {}.get(10,TimeUnit.SECONDS); instrumentation.waitForIdleSync() }
        fun waitUntil(condition: () -> Boolean) {
            val limit = System.currentTimeMillis()+5000
            while (!condition() && System.currentTimeMillis()<limit) Thread.sleep(50)
            assertTrue(condition())
        }
        try {
            // Swap only this instrumentation process's lazy dependencies before launching any UI.
            val replacements = mapOf("store" to store,"localPhotos" to photos,"imports" to imports,"backups" to BackupJobs(app))
            delegates.keys.forEach { member -> member.set(app,lazyOf(replacements.getValue(member.name.substringBefore('$')))) }
            val launchMonitor = instrumentation.addMonitor(MainActivity::class.java.name,null,false)
            try {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("am start -n ${app.packageName}/fi.varastotasku.MainActivity")).bufferedReader().use { it.readText() }
                activity = launchMonitor.waitForActivityWithTimeout(5000) as MainActivity
            } finally { instrumentation.removeMonitor(launchMonitor) }
            drain()
            instrumentation.runOnMainSync {
                field(activity!!,"screen").set(activity,"editBox")
                field(activity!!,"boxId").set(activity,"remaining-draft")
                field(activity!!,"draftName").set(activity,"Keinotekoinen kiertokoe")
                call(activity!!,"render")
            }
            for (method in listOf("pick","camera")) {
                instrumentation.runOnMainSync {
                    MainActivity::class.java.getDeclaredMethod(method,String::class.java).apply { isAccessible = true }.invoke(activity,"box")
                }
                // Wait for the system picker/camera window before returning without taking a picture.
                waitUntil { instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString()?.let { it.startsWith("com.android.") || it.startsWith("com.google.android.") || it.startsWith("com.miui.") } == true }
                repeat(3) {
                    var pending = false
                    instrumentation.runOnMainSync { pending = field(activity!!,"photoTarget").get(activity) != "" }
                    if (pending) {
                        instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
                        Thread.sleep(250)
                    }
                }
                waitUntil {
                    var empty = false
                    instrumentation.runOnMainSync { empty = field(activity!!,"photoTarget").get(activity) == "" }
                    empty
                }
                drain()
                instrumentation.runOnMainSync {
                    assertEquals("Keinotekoinen kiertokoe",field(activity!!,"draftName").get(activity))
                    assertEquals("editBox",field(activity!!,"screen").get(activity))
                    assertEquals("",field(activity!!,"cameraFile").get(activity))
                }
            }
            val image = Bitmap.createBitmap(32,24,Bitmap.Config.ARGB_8888)
            try { input.outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) } } finally { image.recycle() }
            val uri = FileProvider.getUriForFile(app,"${app.packageName}.photos",input).toString()
            app.io.execute { check(gate.await(10,TimeUnit.SECONDS)) }
            val monitor = instrumentation.addMonitor(MainActivity::class.java.name,null,false)
            try {
                instrumentation.runOnMainSync {
                    MainActivity::class.java.getDeclaredMethod("acceptPhotos",String::class.java,List::class.java,File::class.java).apply { isAccessible = true }.invoke(activity,"box",listOf(uri),input)
                    activity!!.recreate()
                }
                activity = monitor.waitForActivityWithTimeout(5000) as MainActivity
            } finally { instrumentation.removeMonitor(monitor); gate.countDown() }
            drain(); drain()
            instrumentation.runOnMainSync {
                assertEquals("Keinotekoinen kiertokoe",field(activity,"draftName").get(activity))
                assertTrue((field(activity,"draftPhoto").get(activity) as String).isNotBlank())
                assertEquals("editBox",field(activity,"screen").get(activity))
            }
        } finally {
            gate.countDown()
            instrumentation.runOnMainSync { activity?.finish(); imports.releaseDraft("remaining-draft") }
            drain()
            delegates.forEach { (member,original) -> member.set(app,original) }
            input.delete(); store.close(); app.deleteDatabase(db)
        }
    }

    @Test fun backupTemporarySpaceMatchesImagesAndIsReleased() {
        val context = instrumentation.targetContext
        val db = "remaining-space-${UUID.randomUUID()}.db"
        val store = InventoryStore(context,db)
        val imageFile = File(File(context.filesDir,"photos").apply { mkdirs() },"remaining-${UUID.randomUUID()}.jpg")
        val zip = File(context.cacheDir,"remaining-${UUID.randomUUID()}.zip")
        var prepared: PreparedRestore? = null
        try {
            val image = Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888)
            val random = java.util.Random(42)
            val pixels = IntArray(512*512) { random.nextInt() or (0xff shl 24) }
            image.setPixels(pixels,0,512,0,0,512,512)
            try { imageFile.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG,70,it) } } finally { image.recycle() }
            val photo = FileProvider.getUriForFile(context,"${context.packageName}.photos",imageFile).toString()
            store.saveBox(Box("space","Tilankäytön koe","",photo,""))
            val archive = BackupArchive(context,store)
            archive.write(zip)
            prepared = zip.inputStream().use { archive.inspect(it) }
            val temporaryBytes = prepared.directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            assertEquals(imageFile.length(),temporaryBytes)
            val directory = prepared.directory
            prepared.dispose(); prepared = null
            assertFalse(directory.exists())
            assertTrue(imageFile.exists())
            instrumentation.sendStatus(0,Bundle().apply { putString("stream","Temporary space: ZIP=${zip.length()} bytes, extracted images=$temporaryBytes bytes; cleanup OK\n") })
        } finally { prepared?.dispose(); zip.delete(); imageFile.delete(); store.close(); context.deleteDatabase(db) }
    }
}
