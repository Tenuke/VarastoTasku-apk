package fi.varastotasku

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.widget.*
import android.window.OnBackInvokedDispatcher
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.Instant
import java.time.format.DateTimeFormatter

@Suppress("DEPRECATION")
class BackupActivity : Activity() {
    private val jobs get() = (application as VarastoApp).backups
    private val observer: () -> Unit = { render(); openPendingSend() }
    private fun dp(value: Int) = (value*resources.displayMetrics.density).toInt()
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { back() }
    }
    override fun onResume() { super.onResume(); jobs.refreshCurrent(); jobs.observe(observer) }
    override fun onPause() { jobs.remove(observer); super.onPause() }
    private fun render() {
        val ink = Color.rgb(30,48,43); val green = Color.rgb(23,107,89)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(244,246,242))
            setOnApplyWindowInsetsListener { view,insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(bars.left+dp(16),bars.top+dp(8),bars.right+dp(16),bars.bottom+dp(8)); insets
            }
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(Button(this).apply { text = "‹"; contentDescription = "Takaisin"; setTextColor(green); setOnClickListener { back() } },LinearLayout.LayoutParams(dp(56),dp(52)))
        header.addView(TextView(this).apply { text = "Varmuuskopiointi"; textSize = 22f; setTextColor(ink); setTypeface(null,Typeface.BOLD) },LinearLayout.LayoutParams(0,-2,1f))
        root.addView(header)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8),dp(8),dp(8),dp(24)) }
        fun paragraph(value: String) { content.addView(TextView(this).apply { text = value; textSize = 16f; setTextColor(ink); setPadding(0,dp(8),0,dp(12)) }) }
        fun button(value: String,action: () -> Unit) { content.addView(Button(this).apply { text = value; isAllCaps = false; setTextColor(green); isEnabled = !jobs.busy; setOnClickListener { action() } }) }
        paragraph("Tallenna koko varasto yhteen ZIP-tiedostoon: laatikot, tavarat, tunnisteet, sijainnit ja kuvat. Kopio on pakattu ilman salasanaa.")
        fun date(value: String?) = value?.let { runCatching {
            Instant.parse(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d.M.yyyy HH:mm"))
        }.getOrNull() }
        paragraph("Viimeisin tiedostoon tallennettu kopio: ${date(jobs.history.savedAt) ?: "Ei kirjattua ajankohtaa"}")
        paragraph(InventoryFingerprint.status(jobs.currentFingerprint,jobs.history.savedFingerprint,jobs.history.savedAt != null))
        paragraph("Lähetykseen luotu kopio: ${date(jobs.history.preparedAt) ?: "Ei kirjattua ajankohtaa"}. Kohdesovelluksen tallennus vahvistetaan erikseen.")
        paragraph(InventoryFingerprint.status(jobs.currentFingerprint,jobs.history.preparedFingerprint,jobs.history.preparedAt != null))
        button("Luo varmuuskopio") {
            val name = "VarastoTasku-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))}.zip"
            launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,name),201)
        }
        button("Lähetä varmuuskopio") { jobs.prepareSend() }
        button("Palauta varmuuskopio") {
            launch(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),202)
        }
        paragraph("Lähetä varmuuskopio luo tuoreen kopion ja avaa kohdesovelluksen valinnan. Valitse esimerkiksi OneDrive, jos se on asennettu ja näkyy valikossa, ja vahvista tallennus siellä. Tiedostoa ei tarvitse etsiä puhelimen kansioista. Luo varmuuskopio tallentaa kopion itse valitsemaasi paikkaan. Uudessa puhelimessa valitse Palauta varmuuskopio.")
        if (jobs.busy) content.addView(ProgressBar(this))
        paragraph(jobs.message)
        jobs.prepared?.let { prepared ->
            val date = Instant.parse(prepared.summary.createdAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d.M.yyyy HH:mm"))
            paragraph("Kopio luotu $date. Palautus korvaa nykyisen varaston kokonaan. Tietoja ei yhdistetä. Tee tarvittaessa nykyisestä varastosta ensin oma kopio.")
            button("Korvaa nykyinen varasto tällä kopiolla") {
                AlertDialog.Builder(this).setTitle("Korvataanko nykyinen varasto?")
                    .setMessage("Nykyiset laatikot, tavarat ja sovelluksen kuvat korvataan tarkistetun kopion sisällöllä: ${prepared.summary.description()}. Alkuperäisiä galleriakuvia ei muuteta.")
                    .setNegativeButton("Peruuta",null).setPositiveButton("Korvaa ja palauta") { _,_ -> jobs.restore() }.show()
            }
            button("Peru palautus") { jobs.cancelPrepared() }
        }
        root.addView(ScrollView(this).apply { addView(content) },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root); root.requestApplyInsets()
    }
    private fun launch(intent: Intent,request: Int) {
        runCatching { startActivityForResult(intent,request) }.onFailure { Toast.makeText(this,"Tiedostovalitsinta ei voitu avata",Toast.LENGTH_LONG).show() }
    }
    private fun openPendingSend() {
        val uri = jobs.takePendingSend() ?: return
        runCatching { startActivity(Intent.createChooser(BackupTransfer.intent(uri),"Lähetä varmuuskopio")) }
            .onFailure { Toast.makeText(this,"Lähetysvalikkoa ei voitu avata. Voit tallentaa kopion Luo varmuuskopio -painikkeella.",Toast.LENGTH_LONG).show() }
    }
    private fun back() {
        if (jobs.busy) Toast.makeText(this,"Odota toiminnon valmistumista",Toast.LENGTH_SHORT).show() else finish()
    }
    override fun onActivityResult(requestCode: Int,resultCode: Int,data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when(requestCode) { 201 -> jobs.export(uri); 202 -> jobs.inspect(uri) }
    }
}
