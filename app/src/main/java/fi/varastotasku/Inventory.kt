package fi.varastotasku

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.Normalizer
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

fun key(value: String) = Normalizer.normalize(value.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)
fun tags(value: String) = value.split(',', '\n').map { Normalizer.normalize(it.trim(), Normalizer.Form.NFC) }.filter { it.isNotEmpty() }.distinctBy(::key)
data class Box(val id: String, val name: String, val location: String, val photo: String, val tags: String)
data class Item(val id: String, val photo: String, val name: String, val description: String, val tags: String) {
    val label get() = name.ifBlank { tags.lineSequence().firstOrNull { it.isNotBlank() } ?: "Nimetön tavara" }
}
data class Hit(val box: Box, val item: Item?)
data class LocationGroup(val location: String,val boxes: List<Box>)
data class Inventory(val boxes: List<Box>, val items: Map<String, Item>, val links: Map<String, List<String>>) {
    fun locationGroups(): List<LocationGroup> {
        val collator = java.text.Collator.getInstance(Locale.forLanguageTag("fi-FI"))
        return boxes.groupBy { key(it.location) }.values.map { group ->
            LocationGroup(group.first().location.trim(),group.sortedWith { a,b -> collator.compare(a.name,b.name) })
        }.sortedWith { a,b ->
            when {
                a.location.isBlank() && b.location.isNotBlank() -> 1
                a.location.isNotBlank() && b.location.isBlank() -> -1
                else -> collator.compare(a.location,b.location)
            }
        }
    }
    fun contents(boxId: String) = links[boxId].orEmpty().mapNotNull(items::get)
    fun attachCandidates(boxId: String,query: String): List<Item> {
        val attached = links[boxId].orEmpty().toSet()
        val matches = if (query.isBlank()) items.keys else search(query).mapNotNull { it.item?.id }.toSet()
        return items.values.filter { it.id !in attached && it.id in matches }.sortedBy { key(it.label) }
    }
    fun search(query: String): List<Hit> {
        val terms = key(query).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return emptyList()
        return boxes.flatMap { box ->
            val own = key("${box.name}\n${box.location}\n${box.tags}")
            val found = contents(box.id).filter { item ->
                val text = own + "\n" + key("${item.name}\n${item.description}\n${item.tags}")
                terms.all(text::contains)
            }.map { Hit(box, it) }
            if (found.isEmpty() && terms.all(own::contains)) listOf(Hit(box, null)) else found
        }
    }
}

class VarastoApp : Application() {
    val io = Executors.newSingleThreadExecutor()
    val store by lazy { InventoryStore(this) }
    val localPhotos by lazy { LocalPhotos(this,store) }
    val backups by lazy { BackupJobs(this) }
    val imports by lazy { PhotoImports(this) }
    val deletion by lazy { PendingDeletion(this) }
    val pdf by lazy { PdfJobs(this) }
}

/** Kaikki kutsut IO-jonossa. Käyttämättömät kuvat jonotetaan poistettaviksi vasta transaktion jälkeen. */
class InventoryStore(context: Context, database: String = "varastotasku.db") : SQLiteOpenHelper(context.applicationContext, database, null, 3) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE boxes(id TEXT PRIMARY KEY,name TEXT NOT NULL,location TEXT NOT NULL,photo TEXT NOT NULL,tags TEXT NOT NULL)")
        db.execSQL("CREATE TABLE items(id TEXT PRIMARY KEY,photo TEXT NOT NULL UNIQUE,name TEXT NOT NULL,description TEXT NOT NULL,tags TEXT NOT NULL)")
        db.execSQL("CREATE TABLE box_items(box_id TEXT NOT NULL REFERENCES boxes(id) ON DELETE CASCADE,item_id TEXT NOT NULL REFERENCES items(id),position INTEGER NOT NULL,PRIMARY KEY(box_id,item_id))")
        createPhotoCopies(db)
        createDeletionQueue(db)
    }
    private fun createPhotoCopies(db: SQLiteDatabase) { db.execSQL("CREATE TABLE photo_copies(source TEXT PRIMARY KEY,photo TEXT NOT NULL UNIQUE)") }
    private fun createDeletionQueue(db: SQLiteDatabase) { db.execSQL("CREATE TABLE pending_photo_deletions(photo TEXT PRIMARY KEY)") }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPhotoCopies(db)
        if (oldVersion < 3) createDeletionQueue(db)
    }
    fun photoCopy(source: String): String? = readableDatabase.rawQuery("SELECT photo FROM photo_copies WHERE source=?",arrayOf(source)).use { if (it.moveToFirst()) it.getString(0) else null }
    fun rememberPhotoCopy(source: String,photo: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertOrThrow("photo_copies",null,ContentValues().apply { put("source",source); put("photo",photo) })
            db.insertWithOnConflict("pending_photo_deletions",null,ContentValues().apply { put("photo",photo) },SQLiteDatabase.CONFLICT_IGNORE)
            // Uudelleen valittu vanha testikuva säilyttää tavaran identiteetin ja liitokset.
            val values = ContentValues().apply { put("photo",photo) }
            db.update("items",values,"photo=?",arrayOf(source)); db.update("boxes",values,"photo=?",arrayOf(source))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun discardImportedPhoto(photo: String) = transaction { db -> queueUnusedPhoto(db,photo) }
    fun snapshot(): Inventory {
        val boxes = mutableListOf<Box>()
        readableDatabase.rawQuery("SELECT id,name,location,photo,tags FROM boxes ORDER BY rowid DESC", null).use { c ->
            while (c.moveToNext()) boxes.add(Box(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4)))
        }
        val items = linkedMapOf<String, Item>()
        readableDatabase.rawQuery("SELECT id,photo,name,description,tags FROM items", null).use { c ->
            while (c.moveToNext()) { val item = Item(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4)); items[item.id] = item }
        }
        val links = linkedMapOf<String, MutableList<String>>()
        readableDatabase.rawQuery("SELECT box_id,item_id FROM box_items ORDER BY position", null).use { c ->
            while (c.moveToNext()) links.getOrPut(c.getString(0)) { mutableListOf() }.add(c.getString(1))
        }
        return Inventory(boxes, items, links)
    }
    fun saveBox(box: Box) {
        require(box.name.isNotBlank()) { "Anna laatikolle nimi" }
        transaction { db ->
        val oldPhoto = db.rawQuery("SELECT photo FROM boxes WHERE id=?",arrayOf(box.id)).use { if (it.moveToFirst()) it.getString(0) else null }
        val values = ContentValues().apply {
            put("id", box.id); put("name", box.name.trim()); put("location", box.location.trim()); put("photo", box.photo); put("tags", tags(box.tags).joinToString("\n"))
        }
        if (db.update("boxes", values, "id=?", arrayOf(box.id)) == 0) db.insertOrThrow("boxes", null, values)
        if (oldPhoto != null && oldPhoto != box.photo) queueUnusedPhoto(db,oldPhoto)
        }
    }
    /** Saman kuvan valitseminen liittää olemassa olevan tavaran tietoineen. */
    fun attach(boxId: String, photos: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            var position = db.rawQuery("SELECT COALESCE(MAX(position),-1)+1 FROM box_items WHERE box_id=?", arrayOf(boxId)).use { it.moveToFirst(); it.getInt(0) }
            photos.distinct().forEach { photo ->
                require(photo.startsWith("content://"))
                val id = db.rawQuery("SELECT id FROM items WHERE photo=?", arrayOf(photo)).use { if (it.moveToFirst()) it.getString(0) else null } ?: UUID.randomUUID().toString().also { id ->
                    db.insertOrThrow("items", null, ContentValues().apply { put("id", id); put("photo", photo); put("name", ""); put("description", ""); put("tags", "") })
                }
                db.insertWithOnConflict("box_items", null, ContentValues().apply { put("box_id", boxId); put("item_id", id); put("position", position++) }, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    /** Lisää vain liitoksen pysyvällä tavaratunnisteella. Ei uutta tavaraa tai kuvakopiota. */
    fun attachExisting(boxId: String,itemId: String) = transaction { db ->
        check(db.rawQuery("SELECT 1 FROM boxes WHERE id=?",arrayOf(boxId)).use { it.moveToFirst() }) { "Laatikkoa ei löydy" }
        check(db.rawQuery("SELECT 1 FROM items WHERE id=?",arrayOf(itemId)).use { it.moveToFirst() }) { "Tavaraa ei löydy" }
        val position = db.rawQuery("SELECT COALESCE(MAX(position),-1)+1 FROM box_items WHERE box_id=?",arrayOf(boxId)).use { it.moveToFirst(); it.getInt(0) }
        db.insertWithOnConflict("box_items",null,ContentValues().apply {
            put("box_id",boxId); put("item_id",itemId); put("position",position)
        },SQLiteDatabase.CONFLICT_IGNORE)
    }
    fun saveItem(item: Item) {
        val count = writableDatabase.update("items", ContentValues().apply {
            put("name", item.name.trim()); put("description", item.description.trim()); put("tags", tags(item.tags).joinToString("\n"))
        }, "id=?", arrayOf(item.id))
        check(count == 1) { "Tavaraa ei löydy" }
    }
    private fun <T> transaction(work: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try { val result = work(db); db.setTransactionSuccessful(); return result } finally { db.endTransaction() }
    }
    fun photoInUse(photo: String): Boolean = readableDatabase.rawQuery(
        "SELECT 1 FROM items WHERE photo=? UNION ALL SELECT 1 FROM boxes WHERE photo=? LIMIT 1",arrayOf(photo,photo)
    ).use { it.moveToFirst() }
    private fun queueUnusedPhoto(db: SQLiteDatabase,photo: String) {
        if (photo.isBlank() || photoInUse(photo)) return
        db.delete("photo_copies","photo=?",arrayOf(photo))
        db.insertWithOnConflict("pending_photo_deletions",null,ContentValues().apply { put("photo",photo) },SQLiteDatabase.CONFLICT_IGNORE)
    }
    private fun removeUnlinkedItem(db: SQLiteDatabase,itemId: String) {
        val photo = db.rawQuery("SELECT photo FROM items WHERE id=? AND NOT EXISTS(SELECT 1 FROM box_items WHERE item_id=items.id)",arrayOf(itemId))
            .use { if (it.moveToFirst()) it.getString(0) else null } ?: return
        db.delete("items","id=?",arrayOf(itemId))
        queueUnusedPhoto(db,photo)
    }
    fun detach(boxId: String,itemId: String) = detachItems(boxId,listOf(itemId))
    fun detachItems(boxId: String,itemIds: List<String>) = transaction { db ->
        require(itemIds.isNotEmpty()) { "Valitse tavarat" }
        itemIds.distinct().forEach { itemId ->
            check(db.delete("box_items","box_id=? AND item_id=?",arrayOf(boxId,itemId)) == 1) { "Tavara ei ole tässä laatikossa" }
            removeUnlinkedItem(db,itemId)
        }
    }
    fun deleteBox(boxId: String) = transaction { db ->
        val items = mutableListOf<String>()
        db.rawQuery("SELECT item_id FROM box_items WHERE box_id=?",arrayOf(boxId)).use { c -> while(c.moveToNext()) items.add(c.getString(0)) }
        val photo = db.rawQuery("SELECT photo FROM boxes WHERE id=?",arrayOf(boxId)).use { if (it.moveToFirst()) it.getString(0) else error("Laatikkoa ei löydy") }
        db.delete("boxes","id=?",arrayOf(boxId))
        items.forEach { removeUnlinkedItem(db,it) }
        queueUnusedPhoto(db,photo)
    }
    /** Kohdeliitos syntyy ennen lähdeliitoksen poistoa samassa transaktiossa. Ei siivousta välissä. */
    fun moveItem(itemId: String,fromBox: String,toBox: String) = moveItems(listOf(itemId),fromBox,toBox)
    fun moveItems(itemIds: List<String>,fromBox: String,toBox: String) = transaction { db ->
        require(itemIds.isNotEmpty()) { "Valitse tavarat" }
        require(fromBox != toBox) { "Valitse toinen laatikko" }
        check(db.rawQuery("SELECT 1 FROM boxes WHERE id=?",arrayOf(toBox)).use { it.moveToFirst() }) { "Kohdelaatikkoa ei löydy" }
        var position = db.rawQuery("SELECT COALESCE(MAX(position),-1)+1 FROM box_items WHERE box_id=?",arrayOf(toBox)).use { it.moveToFirst(); it.getInt(0) }
        itemIds.distinct().forEach { itemId ->
            check(db.rawQuery("SELECT 1 FROM box_items WHERE box_id=? AND item_id=?",arrayOf(fromBox,itemId)).use { it.moveToFirst() }) { "Tavara ei ole lähtölaatikossa" }
            db.insertWithOnConflict("box_items",null,ContentValues().apply { put("box_id",toBox); put("item_id",itemId); put("position",position++) },SQLiteDatabase.CONFLICT_IGNORE)
            check(db.delete("box_items","box_id=? AND item_id=?",arrayOf(fromBox,itemId)) == 1)
        }
    }
    fun pendingPhotoDeletions(): List<String> {
        val result = mutableListOf<String>()
        readableDatabase.rawQuery("SELECT photo FROM pending_photo_deletions",null).use { c -> while(c.moveToNext()) result.add(c.getString(0)) }
        return result
    }
    fun finishPhotoDeletion(photo: String) { writableDatabase.delete("pending_photo_deletions","photo=?",arrayOf(photo)) }
    /** Palautuksen tiedostot on jo tallennettu uusiin nimiin. Vanha varasto korvautuu atomisesti. */
    fun replaceInventory(inventory: Inventory) = transaction { db ->
        val previous = snapshot().let { old -> old.boxes.map { it.photo } + old.items.values.map { it.photo } }
        db.delete("box_items",null,null); db.delete("boxes",null,null); db.delete("items",null,null); db.delete("photo_copies",null,null)
        inventory.boxes.asReversed().forEach { box ->
            db.insertOrThrow("boxes",null,ContentValues().apply {
                put("id",box.id); put("name",box.name); put("location",box.location); put("photo",box.photo); put("tags",box.tags)
            })
        }
        inventory.items.values.forEach { item ->
            db.insertOrThrow("items",null,ContentValues().apply {
                put("id",item.id); put("photo",item.photo); put("name",item.name); put("description",item.description); put("tags",item.tags)
            })
        }
        inventory.links.forEach { (box,items) -> items.forEachIndexed { position,item ->
            db.insertOrThrow("box_items",null,ContentValues().apply { put("box_id",box); put("item_id",item); put("position",position) })
        } }
        previous.distinct().forEach { queueUnusedPhoto(db,it) }
    }
}
