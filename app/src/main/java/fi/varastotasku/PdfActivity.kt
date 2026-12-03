package fi.varastotasku

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowInsets
import android.widget.*
import android.window.OnBackInvokedDispatcher

@Suppress("DEPRECATION")
class PdfActivity : Activity() {
    private val jobs get() = (application as VarastoApp).pdf
    private val selected = linkedSetOf<String>()
    private var photos = true
    private var asText = false
    private var pendingBoxes = arrayListOf<String>()
    private var pendingPhotos = true
    private var pendingText = false
    private val observer: () -> Unit = {
        render()
        jobs.takePreview()?.let { preview ->
            runCatching { startActivity(ListPreview.intent(preview.uri,preview.mime)) }
                .onFailure { Toast.makeText(this,"Sopivaa katselusovellusta ei löytynyt. Voit silti tallentaa luettelon.",Toast.LENGTH_LONG).show() }
        }
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        selected.addAll(state?.getStringArrayList("boxes").orEmpty())
        photos = state?.getBoolean("photos",true) ?: true
        asText = state?.getBoolean("asText",false) ?: false
        pendingBoxes = state?.getStringArrayList("pendingBoxes") ?: arrayListOf()
        pendingPhotos = state?.getBoolean("pendingPhotos",true) ?: true
        pendingText = state?.getBoolean("pendingText",false) ?: false
        if (state == null) intent.getStringExtra("box")?.let { selected.add(it) }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
        jobs.load()
    }
    override fun onResume() { super.onResume(); jobs.observe(observer) }
    override fun onPause() { jobs.remove(observer); super.onPause() }
    override fun onSaveInstanceState(out: Bundle) {
        out.putStringArrayList("boxes",ArrayList(selected)); out.putBoolean("photos",photos)
        out.putStringArrayList("pendingBoxes",pendingBoxes); out.putBoolean("pendingPhotos",pendingPhotos)
        out.putBoolean("asText",asText); out.putBoolean("pendingText",pendingText)
        super.onSaveInstanceState(out)
    }
    private fun render() {
        val dp = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(244,246,242))
            setOnApplyWindowInsetsListener { view,insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(bars.left+(16*dp).toInt(),bars.top+(8*dp).toInt(),bars.right+(16*dp).toInt(),bars.bottom+(8*dp).toInt()); insets
            }
        }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun text(value: String,size: Float = 16f) { rows.addView(TextView(this).apply {
            text = value; textSize = size; setTextColor(Color.rgb(30,48,43)); setPadding(0,(8*dp).toInt(),0,(8*dp).toInt())
        }) }
        fun button(value: String,action: () -> Unit) = Button(this).also {
            it.text = value; it.isAllCaps = false; it.isEnabled = !jobs.busy
            it.setOnClickListener { if (!jobs.busy) action() }; rows.addView(it)
        }
        button("‹ Takaisin") { back() }
        text("Sisältöluettelo",24f)
        text("Valitse laatikot ja tiedostomuoto. PDF ja TXT ovat tulostettavia luetteloita.")
        val modes = RadioGroup(this)
        val withPhotos = RadioButton(this).apply { id = android.view.View.generateViewId(); text = "PDF - kuvat ja teksti"; isEnabled = !jobs.busy }
        val textOnly = RadioButton(this).apply { id = android.view.View.generateViewId(); text = "PDF - pelkkä teksti"; isEnabled = !jobs.busy }
        val txt = RadioButton(this).apply { id = android.view.View.generateViewId(); text = "TXT - tekstitiedosto"; isEnabled = !jobs.busy }
        modes.addView(withPhotos); modes.addView(textOnly); modes.addView(txt)
        modes.check(if (asText) txt.id else if (photos) withPhotos.id else textOnly.id)
        modes.setOnCheckedChangeListener { _,id -> photos = id == withPhotos.id; asText = id == txt.id }
        rows.addView(modes)
        val boxes = jobs.inventory?.locationGroups()?.flatMap { it.boxes }.orEmpty()
        if (!jobs.busy && jobs.inventory != null) selected.retainAll(boxes.map { it.id }.toSet())
        val count = TextView(this); rows.addView(count)
        val preview = button("Esikatsele") {
            jobs.preview(boxes.filter { it.id in selected }.map { it.id },photos,asText)
        }
        val save = button("Tallenna luettelo") {
            pendingBoxes = ArrayList(boxes.filter { it.id in selected }.map { it.id }); pendingPhotos = photos
            pendingText = asText
            if (pendingBoxes.isNotEmpty()) runCatching {
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(if (pendingText) "text/plain" else "application/pdf")
                    .putExtra(Intent.EXTRA_TITLE,"VarastoTasku-sisaltoluettelo."+if (pendingText) "txt" else "pdf"),301)
            }.onFailure { Toast.makeText(this,"Tiedostovalitsinta ei voitu avata",Toast.LENGTH_LONG).show() }
        }
        fun update() {
            count.text = "Valittu ${selected.size} / ${boxes.size} laatikkoa"
            save.isEnabled = !jobs.busy && selected.isNotEmpty()
            preview.isEnabled = !jobs.busy && selected.isNotEmpty()
        }
        button("Valitse kaikki laatikot") { selected.addAll(boxes.map { it.id }); render() }
        if (boxes.isEmpty() && !jobs.busy) text("Luo ensin laatikko.")
        boxes.forEach { box -> rows.addView(CheckBox(this).apply {
            text = "${box.name} → ${box.location.ifBlank { "Ei sijaintia" }} (${jobs.inventory!!.contents(box.id).size} tavaraa)"
            isChecked = box.id in selected; isEnabled = !jobs.busy
            setOnCheckedChangeListener { _,checked -> if (checked) selected.add(box.id) else selected.remove(box.id); update() }
        }) }
        if (jobs.busy) rows.addView(ProgressBar(this))
        text(jobs.message)
        update()
        root.addView(ScrollView(this).apply { addView(rows) },LinearLayout.LayoutParams(-1,-1))
        setContentView(root); root.requestApplyInsets()
    }
    private fun back() {
        if (jobs.busy) Toast.makeText(this,"Odota luettelon valmistumista",Toast.LENGTH_SHORT).show() else finish()
    }
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (requestCode == 301 && resultCode == RESULT_OK) data?.data?.let { jobs.export(it,pendingBoxes.toList(),pendingPhotos,pendingText) }
    }
}
