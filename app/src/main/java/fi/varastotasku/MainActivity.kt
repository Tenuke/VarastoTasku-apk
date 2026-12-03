package fi.varastotasku

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.*
import android.window.OnBackInvokedDispatcher
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

@Suppress("DEPRECATION") // Activity-resultin tila tallennetaan Bundleen myös prosessin kuollessa.
class MainActivity : Activity() {
    private val app get() = application as VarastoApp
    private val photos by lazy { Photos(contentResolver) }
    private var inventory = Inventory(emptyList(), emptyMap(), emptyMap())
    private var screen = "home"
    private var boxId = ""
    private var itemId = ""
    private var selecting = false
    private var attachQuery = ""
    private val selectedItems = linkedSetOf<String>()
    private var query = ""
    private var draftName = ""
    private var draftLocation = ""
    private var draftTags = ""
    private var draftDescription = ""
    private var draftPhoto = ""
    private var photoTarget = ""
    private var cameraFile = ""
    private var generation = 0
    private var localBusy = false
    private var busy: Boolean
        get() = localBusy || app.imports.busy || app.deletion.busy || app.pdf.busy
        set(value) { localBusy = value }
    private val importObserver: () -> Unit = {
        app.imports.drafts[boxId]?.let { draftPhoto = it }
        app.imports.takeResult()?.let { result ->
            if (result.error != null) toast("Kuvan lisäys epäonnistui: " + result.error)
            else if (boxId == result.box) {
                capture()
                screen = if (result.target == "box") "editBox" else "box"
            }
            reload()
        }
    }
    private var seenRestoreGeneration = 0L
    private var deletionDialog: AlertDialog? = null
    private val deletionObserver: () -> Unit = {
        val pending = app.deletion.target
        if (pending == null) {
            deletionDialog?.dismiss(); deletionDialog = null
        } else {
            if (deletionDialog == null) {
                deletionDialog = AlertDialog.Builder(this)
                    .setTitle("Poisto odottaa: ${pending.label}")
                    .setMessage("")
                    .setCancelable(false)
                    .setNeutralButton("Poista",null)
                    .setNegativeButton("Peruuta poisto", null).create().also { dialog ->
                        dialog.show()
                        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).apply {
                            backgroundTintList = android.content.res.ColorStateList.valueOf(green)
                            setTextColor(Color.WHITE)
                            isAllCaps = false
                            setOnClickListener { app.deletion.commitNow() }
                        }
                        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
                            if (app.deletion.cancel()) toast("Poisto peruttu")
                        }
                    }
            }
            deletionDialog?.setMessage(if (app.deletion.committing) "Poistetaan…" else
                "Voit perua poiston vielä ${app.deletion.secondsLeft} sekunnin ajan. Tiedot ja kuvat säilyvät siihen asti. Poista tekee poiston heti.")
            deletionDialog?.getButton(AlertDialog.BUTTON_NEGATIVE)?.isEnabled = !app.deletion.committing && app.deletion.secondsLeft > 0
            deletionDialog?.getButton(AlertDialog.BUTTON_NEUTRAL)?.isEnabled = !app.deletion.committing
        }
        app.deletion.takeResult()?.let { result ->
            if (result.error != null) toast("Poisto epäonnistui: ${result.error}")
            else {
                selecting = false; selectedItems.clear()
                screen = if (result.target.isBoxDeletion) "home" else "box"; boxId = result.target.box
            }
            reload()
        }
    }
    private val backupObserver: () -> Unit = {
        if (seenRestoreGeneration != app.backups.restoreGeneration) {
            seenRestoreGeneration = app.backups.restoreGeneration
            screen = "home"; query = ""
            surface("VarastoTasku"); body.addView(label("Avataan palautettua varastoa…")); reload()
        }
    }
    private var fields = emptyList<EditText>()
    private lateinit var body: LinearLayout
    private val green = Color.rgb(23,107,89)
    private val ink = Color.rgb(30,48,43)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state != null) {
            attachQuery = state.getString("attachQuery","")
            selecting = state.getBoolean("selecting",false)
            selectedItems.addAll(state.getStringArrayList("selectedItems").orEmpty())
            screen = state.getString("screen", "home"); boxId = state.getString("box", ""); itemId = state.getString("item", "")
            query = state.getString("query", ""); draftName = state.getString("name", ""); draftLocation = state.getString("location", "")
            draftTags = state.getString("tags", ""); draftDescription = state.getString("description", ""); draftPhoto = state.getString("photo", "")
            photoTarget = state.getString("photoTarget", ""); cameraFile = state.getString("cameraFile", "")
        }
        if (screen == "editBox" && draftPhoto.isNotBlank()) {
            app.localPhotos.protect(draftPhoto)
            app.imports.drafts.putIfAbsent(boxId,draftPhoto)
        }
        if (cameraFile.isNotBlank()) {
            val pendingCamera = File(File(cacheDir,"camera-captures"),cameraFile)
            app.localPhotos.protect(FileProvider.getUriForFile(this,"$packageName.photos",pendingCamera).toString())
        }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        surface("VarastoTasku"); body.addView(label("Avataan varastoa…"))
        reload()
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putString("attachQuery",attachQuery)
        out.putBoolean("selecting",selecting)
        out.putStringArrayList("selectedItems",ArrayList(selectedItems))
        capture()
        out.putString("screen", screen); out.putString("box", boxId); out.putString("item", itemId); out.putString("query", query)
        out.putString("name", draftName); out.putString("location", draftLocation); out.putString("tags", draftTags)
        out.putString("description", draftDescription); out.putString("photo", draftPhoto); out.putString("photoTarget", photoTarget); out.putString("cameraFile", cameraFile)
        super.onSaveInstanceState(out)
    }
    override fun onDestroy() { generation++; photos.close(); super.onDestroy() }
    override fun onResume() {
        super.onResume()
        app.backups.observe(backupObserver)
        app.imports.observe(importObserver)
        app.deletion.observe(deletionObserver)
    }
    override fun onPause() {
        app.deletion.remove(deletionObserver)
        deletionDialog?.dismiss(); deletionDialog = null
        app.imports.remove(importObserver); app.backups.remove(backupObserver); super.onPause()
    }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun reload() {
        val request = generation
        app.io.execute {
            val result = runCatching { runCatching { app.localPhotos.cleanPending() }; app.store.snapshot() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                result.onSuccess { inventory = it; if (request == generation) render() }.onFailure { toast("Varaston avaaminen epäonnistui: ${it.message}") }
            }
        }
    }
    private fun write(work: () -> Unit, done: () -> Unit) {
        if (busy || app.backups.busy) return
        busy = true
        app.io.execute {
            val result = runCatching { work(); runCatching { app.localPhotos.cleanPending() }; app.store.snapshot() }
            runOnUiThread {
                busy = false
                if (!isDestroyed) result.onSuccess { inventory = it; done() }.onFailure { toast("Tallennus epäonnistui: ${it.message}") }
            }
        }
    }
    private fun surface(title: String) {
        generation++; photos.clear(); fields = emptyList()
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(244,246,242))
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(dp(16) + bars.left, bars.top + dp(8), dp(16) + bars.right, maxOf(bars.bottom, ime.bottom) + dp(8)); insets
            }
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        if (screen != "home") header.addView(Button(this).apply { text = "‹"; contentDescription = "Takaisin"; setOnClickListener { back() } }, LinearLayout.LayoutParams(dp(56), dp(52)))
        header.addView(label(title, 25f).apply { setTypeface(null, Typeface.BOLD) }, LinearLayout.LayoutParams(0,-2,1f))
        header.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_more); setColorFilter(ink)
            contentDescription = "Lisää vaihtoehtoja"
            setBackgroundResource(android.R.drawable.list_selector_background)
            setPadding(dp(12),dp(12),dp(12),dp(12))
            setOnClickListener { anchor ->
                if (!busy) PopupMenu(this@MainActivity,anchor).apply {
                    menu.add("Varmuuskopiointi").setOnMenuItemClickListener {
                        if (screen == "editBox" || screen == "editItem") toast("Tallenna tai peru muokkaus ennen varmuuskopiointia")
                        else startActivity(Intent(this@MainActivity,BackupActivity::class.java))
                        true
                    }
                    menu.add("Sisältöluettelo (PDF / TXT)").setOnMenuItemClickListener {
                        if (app.backups.busy) toast("Odota varmuuskopioinnin tai palautuksen valmistumista")
                        else if (screen == "editBox" || screen == "editItem") toast("Tallenna tai peru muokkaus ennen sisältöluetteloa")
                        else startActivity(Intent(this@MainActivity,PdfActivity::class.java).apply {
                            if (screen == "box" || screen == "item") putExtra("box",boxId)
                        })
                        true
                    }
                    menu.add("Ohjeet").setOnMenuItemClickListener {
                        capture()
                        startActivity(Intent(this@MainActivity,HelpActivity::class.java)); true
                    }
                    menu.add("Tietoja sovelluksesta").setOnMenuItemClickListener {
                        capture()
                        startActivity(Intent(this@MainActivity,AboutActivity::class.java)); true
                    }
                }.show()
            }
        },LinearLayout.LayoutParams(dp(48),dp(48)))
        body.addView(header)
        setContentView(body); body.requestApplyInsets()
    }
    private fun label(value: String, size: Float = 16f) = TextView(this).apply {
        text = value; textSize = size; setTextColor(ink); setPadding(dp(4), dp(8), dp(4), dp(8))
    }
    private fun button(parent: LinearLayout, value: String, action: () -> Unit) = Button(this).also {
        it.text = value; it.isAllCaps = false; it.setTextColor(green)
        it.setOnClickListener {
            if (app.backups.busy) toast("Odota varmuuskopioinnin tai palautuksen valmistumista")
            else if (!busy) action()
        }; parent.addView(it)
    }
    private fun content(): LinearLayout {
        val scroll = ScrollView(this)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(column); body.addView(scroll, LinearLayout.LayoutParams(-1,0,1f)); return column
    }
    private fun card(parent: LinearLayout): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(10),dp(8),dp(10),dp(8)); setBackgroundColor(Color.WHITE)
        parent.addView(this, LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,dp(8),0,dp(6)) })
    }
    private fun picture(parent: LinearLayout, uri: String, description: String, height: Int = 160, action: (() -> Unit)? = null) {
        val frame = FrameLayout(this)
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = description; setBackgroundColor(Color.rgb(230,236,229)) }
        val status = label(if (uri.isBlank()) "Ei kuvaa" else "Ladataan kuvaa…", 14f)
        frame.addView(image, FrameLayout.LayoutParams(-1,dp(height)))
        frame.addView(status, FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        if (action != null) frame.setOnClickListener { if (!busy && !app.backups.busy) action() }
        parent.addView(frame)
        if (uri.isNotBlank()) photos.bind(image,uri) { ok -> status.text = if (ok) "" else "Kuva puuttuu tai sen lukuoikeus on menetetty"; status.visibility = if (ok) View.GONE else View.VISIBLE }
    }
    private fun render() {
        when (screen) {
            "editBox" -> editBox()
            "editItem" -> editItem()
            "box" -> showBox()
            "item" -> showItem()
            "attach" -> showExistingItems()
            else -> home()
        }
    }
    private fun home() {
        selecting = false; selectedItems.clear()
        screen = "home"; surface("VarastoTasku")
        val searchRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.search_background)
            setPadding(dp(16),dp(4),dp(12),dp(4))
            setAddStatesFromChildren(true)
        }
        searchRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search); setColorFilter(green)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(dp(24),dp(24)))
        val search = EditText(this).apply {
            hint = "Hae varastosta…"; contentDescription = "Haku"; setSingleLine(); setText(query)
            textSize = 18f; setTextColor(ink); setHintTextColor(Color.rgb(83,103,94))
            background = null; minHeight = dp(52); setPadding(dp(12),dp(8),0,dp(8))
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _,action,_ ->
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); true } else false
            }
        }
        searchRow.addView(search,LinearLayout.LayoutParams(0,-2,1f))
        body.addView(searchRow,LinearLayout.LayoutParams(-1,-2).apply { setMargins(0,dp(12),0,0) })
        body.addView(label("Tavaran nimi, tunniste, laatikko tai sijainti.",14f).apply { setTextColor(Color.rgb(83,103,94)) })
        button(body,"+ Uusi laatikko") {
            boxId = UUID.randomUUID().toString(); draftName = ""; draftLocation = ""; draftTags = ""; draftPhoto = ""; screen = "editBox"; render()
        }
        val rows = content()
        fun filter() {
            photos.clear(); rows.removeAllViews()
            if (query.isBlank()) {
                rows.addView(label("Laatikot · ${inventory.boxes.size}",18f))
                if (inventory.boxes.isEmpty()) rows.addView(label("Varastosi on vielä tyhjä. Luo ensimmäinen laatikko ja lisää siihen tavaroiden kuvia."))
                inventory.locationGroups().forEach { group ->
                    val count = if (group.boxes.size == 1) "1 laatikko" else "${group.boxes.size} laatikkoa"
                    rows.addView(label("${group.location.ifBlank { "Sijainti puuttuu" }} · $count",19f).apply {
                        setTypeface(null,Typeface.BOLD); setAccessibilityHeading(true)
                    })
                    group.boxes.forEach { box ->
                    val row = card(rows)
                    picture(row,box.photo,"Laatikon ${box.name} kuva",130) { openBox(box.id) }
                    button(row,box.name) { openBox(box.id) }
                    row.addView(label("${inventory.contents(box.id).size} tavaraa",14f))
                    }
                }
            } else {
                val hits = inventory.search(query)
                rows.addView(label("Hakutulokset · ${hits.size}",18f))
                if (hits.isEmpty()) rows.addView(label("Ei osumia. Kokeile tavaran nimeä tai tunnistetta."))
                hits.forEach { hit ->
                    val row = card(rows)
                    val action = { if (hit.item != null) openItem(hit.box.id,hit.item.id) else openBox(hit.box.id) }
                    val thumbs = LinearLayout(this)
                    val itemPhoto = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    thumbs.addView(itemPhoto,LinearLayout.LayoutParams(0,-2,2f))
                    picture(itemPhoto,hit.item?.photo ?: hit.box.photo,"Hakutuloksen kuva",120,action)
                    if (hit.item != null) {
                        val boxPhoto = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                        thumbs.addView(boxPhoto,LinearLayout.LayoutParams(0,-2,1f)); picture(boxPhoto,hit.box.photo,"Laatikon kuva",120) { openBox(hit.box.id) }
                    }
                    row.addView(thumbs)
                    button(row,listOfNotNull(hit.item?.label,hit.box.name,hit.box.location.ifBlank { "Ei sijaintia" }).joinToString(" → "),action)
                }
            }
        }
        filter()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s.toString(); filter() }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    private fun hideKeyboard() { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(body.windowToken,0) }
    private fun openBox(id: String) { hideKeyboard(); boxId = id; screen = "box"; render() }
    private fun showBox() {
        val box = inventory.boxes.firstOrNull { it.id == boxId } ?: return home()
        if (selecting) { showSelection(box); return }
        surface(box.name)
        val rows = content()
        rows.addView(label("Sijainti: ${box.location.ifBlank { "Ei annettu" }}",18f))
        picture(rows,box.photo,"Laatikon oma kuva",190) { beginBoxEdit(box) }
        button(rows,"Muokkaa laatikon tietoja") { beginBoxEdit(box) }
        button(rows,"Poista laatikko") {
            AlertDialog.Builder(this).setTitle("Poistetaanko ${box.name}?")
                .setMessage("Laatikko poistetaan. Vain tässä laatikossa olevat tavarat poistetaan tietoineen, ja niiden käyttämättömät kuvakopiot siivotaan. Muualla käytössä olevat tavarat ja kuvat sekä alkuperäiset galleriakuvat säilyvät.")
                .setNegativeButton("Peruuta",null).setPositiveButton("Poista laatikko") { _, _ ->
                    app.deletion.start(PendingDeletion.Target(box.id,null,box.name))
                }.show()
        }.setTextColor(Color.rgb(165,42,42))
        if (box.tags.isNotBlank()) rows.addView(label("Laatikon tunnisteet: ${box.tags.replace('\n', ',')}",14f))
        rows.addView(label("Tavarat · ${inventory.contents(boxId).size}",21f))
        button(rows,"+ Lisää tavarakuvia") { choosePhoto("item") }
        button(rows,"Liitä olemassa oleva tavara varastosta") { attachQuery = ""; screen = "attach"; render() }
        if (inventory.contents(boxId).isNotEmpty()) button(rows,"Valitse useita tavaroita") {
            selecting = true; selectedItems.clear(); render()
        }
        if (inventory.contents(boxId).isEmpty()) rows.addView(label("Lisää tavaran kuva galleriasta tai ota uusi kuva."))
        inventory.contents(boxId).forEach { item ->
            val row = card(rows)
            picture(row,item.photo,"Tavaran ${item.label} kuva",170) { openItem(box.id,item.id) }
            button(row,item.label) { openItem(box.id,item.id) }
            if (item.tags.isNotBlank()) row.addView(label(item.tags.replace("\n", ", "),14f))
        }
    }
    private fun showExistingItems() {
        val box = inventory.boxes.firstOrNull { it.id == boxId } ?: return home()
        surface("Liitä tavara varastosta")
        body.addView(label("Kohde: ${box.name} → ${box.location.ifBlank { "Ei sijaintia" }}"))
        body.addView(label("Liittäminen lisää tavaran tähän laatikkoon. Aiemmat laatikkoliitokset säilyvät. Tässä laatikossa jo olevia tavaroita ei näytetä.",14f))
        val search = EditText(this).apply {
            hint = "Hae tavaraa, tunnistetta, laatikkoa tai sijaintia"
            contentDescription = "Hae olemassa olevista tavaroista"
            setSingleLine(); setText(attachQuery)
        }
        body.addView(search)
        val rows = content()
        fun filter() {
            photos.clear(); rows.removeAllViews()
            val candidates = inventory.attachCandidates(box.id,attachQuery)
            rows.addView(label("Liitettävät tavarat · ${candidates.size}",18f))
            if (candidates.isEmpty()) rows.addView(label(if (attachQuery.isBlank())
                "Varastossa ei ole muita tähän laatikkoon liitettäviä tavaroita." else "Ei osumia. Kokeile toista hakusanaa."))
            candidates.forEach { item ->
                val row = card(rows)
                val current = inventory.boxes.filter { item.id in inventory.links[it.id].orEmpty() }
                    .joinToString("\n") { "${it.name} → ${it.location.ifBlank { "Ei sijaintia" }}" }
                fun attach() {
                    hideKeyboard()
                    AlertDialog.Builder(this).setTitle("Liitetäänkö ${item.label}?")
                        .setMessage("Kohde: ${box.name} → ${box.location.ifBlank { "Ei sijaintia" }}\nTavaran kuva, tiedot ja aiemmat laatikkoliitokset säilyvät. Tavaraan tehdyt myöhemmät muutokset näkyvät kaikissa sen laatikoissa.")
                        .setNegativeButton("Peruuta",null).setPositiveButton("Liitä tähän laatikkoon") { _,_ ->
                            write({ app.store.attachExisting(box.id,item.id) }) { openItem(box.id,item.id) }
                        }.show()
                }
                picture(row,item.photo,"Tavaran ${item.label} kuva",130) { attach() }
                button(row,"Liitä: ${item.label}") { attach() }
                if (item.tags.isNotBlank()) row.addView(label(item.tags.replace("\n",", "),14f))
                row.addView(label("Nykyiset laatikot:\n${current.ifBlank { "Ei laatikkoliitoksia" }}",14f))
            }
        }
        filter()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) {}
            override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) { attachQuery = s.toString(); filter() }
            override fun afterTextChanged(s: Editable?) {}
        })
    }
    private fun showSelection(box: Box) {
        val items = inventory.contents(box.id)
        selectedItems.retainAll(items.map { it.id }.toSet())
        surface("Valitse tavarat")
        body.addView(label("${box.name} → ${box.location.ifBlank { "Ei sijaintia" }}"))
        val count = label(""); body.addView(count)
        val rows = content()
        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; rows.addView(actions)
        fun chosen() = items.filter { it.id in selectedItems }.map { it.id }
        val move = button(actions,"Siirrä valitut toiseen laatikkoon") {
            val ids = chosen()
            val targets = inventory.boxes.filter { it.id != box.id }
            if (targets.isEmpty()) { toast("Luo ensin toinen laatikko"); return@button }
            AlertDialog.Builder(this).setTitle("Siirrä ${ids.size} tavaraa laatikkoon")
                .setItems(targets.map { "${it.name} → ${it.location.ifBlank { "Ei sijaintia" }}" }.toTypedArray()) { _,index ->
                    val target = targets[index]
                    AlertDialog.Builder(this).setTitle("Siirretäänkö ${ids.size} tavaraa?")
                        .setMessage("${box.name} → ${target.name} → ${target.location.ifBlank { "Ei sijaintia" }}\nTavaroiden tiedot ja kuvat säilyvät. Liitokset lähtölaatikosta poistetaan.")
                        .setNegativeButton("Peruuta",null).setPositiveButton("Siirrä") { _,_ ->
                            write({ app.store.moveItems(ids,box.id,target.id) }) {
                                selecting = false; selectedItems.clear(); openBox(target.id)
                            }
                        }.show()
                }.setNegativeButton("Peruuta",null).show()
        }
        val detach = button(actions,"Irrota valitut tästä laatikosta") {
            val ids = chosen()
            val lastLinks = ids.count { id -> inventory.boxes.none { it.id != box.id && id in inventory.links[it.id].orEmpty() } }
            AlertDialog.Builder(this).setTitle("Irrotetaanko ${ids.size} tavaraa?")
                .setMessage("Laatikko: ${box.name}\n$lastLinks tavaraa poistetaan viimeisestä laatikostaan tietoineen. Käyttämättömät omat kuvat siivotaan. Muissa laatikoissa olevat tavarat, kansikuvina käytetyt kuvat ja alkuperäiset galleriakuvat säilyvät. Irrotus tehdään heti vahvistuksen jälkeen.")
                .setNegativeButton("Peruuta",null).setPositiveButton("Irrota valitut") { _,_ ->
                    write({ app.store.detachItems(box.id,ids) }) {
                        selecting = false; selectedItems.clear(); screen = "box"; render()
                    }
                }.show()
        }
        fun update() {
            count.text = "Valittu ${selectedItems.size} / ${items.size} tavaraa"
            move.isEnabled = selectedItems.isNotEmpty(); detach.isEnabled = selectedItems.isNotEmpty()
        }
        button(actions,"Valitse kaikki") { selectedItems.addAll(items.map { it.id }); render() }
        button(actions,"Lopeta valinta") { selecting = false; selectedItems.clear(); render() }
        items.forEach { item ->
            val row = card(rows)
            val check = CheckBox(this).apply {
                text = item.label; isChecked = item.id in selectedItems
                setOnCheckedChangeListener { _,checked ->
                    if (checked) selectedItems.add(item.id) else selectedItems.remove(item.id)
                    update()
                }
            }
            row.addView(check)
            picture(row,item.photo,"Tavaran ${item.label} kuva",100) { check.performClick() }
        }
        update()
    }
    private fun beginBoxEdit(box: Box) {
        draftName = box.name; draftLocation = box.location; draftPhoto = box.photo; draftTags = box.tags.replace("\n", ", "); screen = "editBox"; render()
    }
    private fun field(parent: LinearLayout, name: String, value: String, multiline: Boolean = false,suggestTags: Boolean = false): EditText {
        parent.addView(label(name,14f))
        val input = if (suggestTags) MultiAutoCompleteTextView(this).apply {
            val names = tags((inventory.items.values.map { it.tags }+inventory.boxes.map { it.tags }).joinToString("\n"))
            val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("fi-FI"))
            setAdapter(ArrayAdapter(this@MainActivity,android.R.layout.simple_dropdown_item_1line,names.sortedWith { a,b -> collator.compare(a,b) }))
            threshold = 1
            setTokenizer(object : MultiAutoCompleteTextView.Tokenizer {
                override fun findTokenStart(text: CharSequence,cursor: Int): Int {
                    var start = cursor
                    while (start > 0 && text[start-1] != ',' && text[start-1] != '\n') start--
                    while (start < cursor && text[start].isWhitespace()) start++
                    return start
                }
                override fun findTokenEnd(text: CharSequence,cursor: Int): Int {
                    var end = cursor
                    while (end < text.length && text[end] != ',' && text[end] != '\n') end++
                    return end
                }
                override fun terminateToken(text: CharSequence): CharSequence = text.toString().trim()+", "
            })
        } else EditText(this)
        input.apply { hint = name; contentDescription = name; setText(value); setSingleLine(!multiline); parent.addView(this) }
        if (suggestTags) parent.addView(label("Kirjoita tunnisteen alku ja valitse ehdotus, tai kirjoita uusi tunniste.",14f))
        return input
    }
    private fun editBox() {
        surface("Laatikon tiedot")
        val form = content()
        fields = listOf(field(form,"Laatikon nimi",draftName),field(form,"Sijainti",draftLocation),field(form,"Laatikon tunnisteet (pilkuilla)",draftTags,true,true))
        picture(form,draftPhoto,"Laatikon kuva",180)
        button(form,"Valitse galleriasta") { capture(); pick("box") }
        button(form,"Ota kuva") { capture(); camera("box") }
        button(body,"Tallenna laatikko") {
            capture()
            if (draftName.isBlank()) { toast("Anna laatikolle nimi"); return@button }
            val box = Box(boxId,draftName,draftLocation,draftPhoto,draftTags)
            write({ app.store.saveBox(box) }) { app.imports.releaseDraft(box.id); screen = "box"; render() }
        }
    }
    private fun openItem(box: String, item: String) { hideKeyboard(); boxId = box; itemId = item; screen = "item"; render() }
    private fun showItem() {
        val box = inventory.boxes.firstOrNull { it.id == boxId } ?: return home()
        val item = inventory.items[itemId] ?: return openBox(boxId)
        surface(item.label)
        val details = content()
        details.addView(label("${box.name} → ${box.location.ifBlank { "Ei sijaintia" }}",18f))
        val status = label("Ladataan kuvaa…",14f); details.addView(status)
        val image = ZoomImageView(this) { delta ->
            val items = inventory.contents(boxId)
            val next = items.indexOfFirst { it.id == itemId } + delta
            if (next in items.indices) openItem(boxId,items[next].id)
        }
        details.addView(image,LinearLayout.LayoutParams(-1,dp(280)))
        photos.bind(image,item.photo,true) { ok -> status.text = if (ok) "" else "Kuva puuttuu tai sen lukuoikeus on menetetty"; status.visibility = if (ok) View.GONE else View.VISIBLE }
        if (item.tags.isNotBlank()) details.addView(label(item.tags.replace("\n", ", ")))
        if (item.description.isNotBlank()) details.addView(label(item.description))
        button(details,"Muokkaa tavaran tunnisteita ja tietoja") {
            draftName = item.name; draftTags = item.tags.replace("\n", ", "); draftDescription = item.description; screen = "editItem"; render()
        }
        val nav = LinearLayout(this)
        val items = inventory.contents(boxId)
        val index = items.indexOfFirst { it.id == itemId }
        button(nav,"‹ Edellinen") { if (index > 0) openItem(boxId,items[index-1].id) }.isEnabled = index > 0
        button(nav,"Seuraava ›") { if (index+1 < items.size) openItem(boxId,items[index+1].id) }.isEnabled = index+1 < items.size
        details.addView(nav)
        button(details,"Siirrä toiseen laatikkoon") {
            val targets = inventory.boxes.filter { it.id != box.id }
            if (targets.isEmpty()) { toast("Luo ensin toinen laatikko, johon tavaran voi siirtää"); return@button }
            AlertDialog.Builder(this).setTitle("Siirrä tavara laatikkoon")
                .setItems(targets.map { "${it.name} → ${it.location.ifBlank { "Ei sijaintia" }}" }.toTypedArray()) { _,index ->
                    val target = targets[index]
                    write({ app.store.moveItem(item.id,box.id,target.id) }) { openItem(target.id,item.id) }
                }.setNegativeButton("Peruuta",null).show()
        }
        button(details,"Irrota tavara tästä laatikosta") {
            val elsewhere = inventory.boxes.any { it.id != box.id && inventory.contents(it.id).any { linked -> linked.id == item.id } }
            val message = if (elsewhere) "Tavara irrotetaan laatikosta ${box.name}. Se on myös toisessa laatikossa, joten sen tiedot ja kuva säilyvät."
                else "Tavara poistetaan viimeisestä laatikostaan ja sen tiedot poistetaan. Sovelluksen kuvakopio poistetaan, ellei kuva ole laatikon omana kuvana. Alkuperäinen galleriakuva säilyy. Siirrä tavara toiseen laatikkoon, jos haluat säilyttää sen."
            AlertDialog.Builder(this).setTitle("Irrotetaanko tavara?").setMessage(message)
                .setNegativeButton("Peruuta",null).setPositiveButton("Irrota") { _, _ ->
                    write({ app.store.detach(box.id,item.id) }) { screen = "box"; render() }
                }.show()
        }
    }
    private fun editItem() {
        val box = inventory.boxes.firstOrNull { it.id == boxId } ?: return home()
        val item = inventory.items[itemId] ?: return openBox(boxId)
        surface("Tavaran tiedot")
        val form = content()
        form.addView(label("${box.name} → ${box.location.ifBlank { "Ei sijaintia" }}"))
        picture(form,item.photo,"Muokattavan tavaran kuva",140)
        fields = listOf(field(form,"Tavaran nimi (valinnainen)",draftName),field(form,"Tavaran tunnisteet (pilkuilla)",draftTags,true,true),field(form,"Selite (valinnainen)",draftDescription,true))
        form.addView(label("Lisää, muuta tai poista tunnisteita tekstikentässä. Tiedot kuuluvat tavaralle.",14f))
        button(body,"Tallenna tavara") {
            capture()
            val saved = item.copy(name=draftName,tags=draftTags,description=draftDescription)
            write({ app.store.saveItem(saved) }) { screen = "box"; render() }
        }
    }
    private fun capture() {
        if (fields.size != 3) return
        if (screen == "editBox") { draftName = fields[0].text.toString(); draftLocation = fields[1].text.toString(); draftTags = fields[2].text.toString() }
        if (screen == "editItem") { draftName = fields[0].text.toString(); draftTags = fields[1].text.toString(); draftDescription = fields[2].text.toString() }
    }
    private fun choosePhoto(target: String) {
        AlertDialog.Builder(this).setTitle("Lisää kuva").setItems(arrayOf("Valitse galleriasta","Ota kuva")) { _, index -> if (index == 0) pick(target) else camera(target) }.show()
    }
    private fun pick(target: String) {
        photoTarget = target
        val intent = Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
        if (target == "item") intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, minOf(30,MediaStore.getPickImagesMaxLimit()))
        runCatching { startActivityForResult(intent,101) }.onFailure { toast("Kuvanvalitsinta ei voitu avata"); photoTarget = "" }
    }
    private fun camera(target: String) {
        photoTarget = target
        runCatching {
            val folder = File(cacheDir,"camera-captures").apply { mkdirs() }
            val file = File.createTempFile("kuva-", ".jpg", folder)
            cameraFile = file.name
            val uri = FileProvider.getUriForFile(this,"$packageName.photos",file)
            app.localPhotos.protect(uri.toString())
            app.io.execute { app.store.discardImportedPhoto(uri.toString()) }
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            intent.clipData = ClipData.newRawUri("Kuva",uri)
            startActivityForResult(intent,102)
        }.onFailure { cancelCamera(); photoTarget = ""; toast("Kameraa ei voitu avata") }
    }
    private fun cancelCamera() {
        if (cameraFile.isNotBlank()) {
            val uri = FileProvider.getUriForFile(this,"$packageName.photos",File(File(cacheDir,"camera-captures"),cameraFile)).toString()
            app.localPhotos.release(uri)
            app.io.execute { app.store.discardImportedPhoto(uri); app.localPhotos.cleanPending() }
        }
        cameraFile = ""
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode != 101 && requestCode != 102) return
        if (resultCode != RESULT_OK) { if (requestCode == 102) cancelCamera(); photoTarget = ""; return }
        val target = photoTarget
        photoTarget = ""
        if (requestCode == 102) {
            val file = File(File(cacheDir,"camera-captures"),cameraFile)
            if (cameraFile.isBlank() || !file.isFile || file.length() == 0L) { cancelCamera(); toast("Kuvaa ei tallentunut"); return }
            val uri = FileProvider.getUriForFile(this,"$packageName.photos",file).toString()
            cameraFile = ""; acceptPhotos(target,listOf(uri),file)
        } else {
            val selected = mutableListOf<Uri>()
            data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) selected.add(clip.getItemAt(i).uri) }
            if (selected.isEmpty()) data?.data?.let(selected::add)
            if (selected.isNotEmpty()) acceptPhotos(target,selected.distinct().map(Uri::toString))
        }
    }
    private fun acceptPhotos(target: String, uris: List<String>, cameraSource: File? = null) {
        capture()
        app.imports.start(boxId,target,uris,cameraSource)
    }
    private fun back() {
        if (busy) return
        if (selecting) { selecting = false; selectedItems.clear(); render(); return }
        hideKeyboard()
        when (screen) {
            "editBox", "editItem" -> AlertDialog.Builder(this).setTitle("Hylätäänkö tallentamattomat muutokset?")
                .setNegativeButton("Jatka muokkausta",null).setPositiveButton("Hylkää") { _, _ ->
                    if (screen == "editBox") app.imports.releaseDraft(boxId)
                    screen = if (screen == "editItem") "item" else if (inventory.boxes.any { it.id == boxId }) "box" else "home"; render()
                }.show()
            "item", "attach" -> { screen = "box"; render() }
            "box" -> { screen = "home"; render() }
            else -> { query = ""; render() }
        }
    }
}
