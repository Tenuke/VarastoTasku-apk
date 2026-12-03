package fi.varastotasku

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.widget.*
import android.window.OnBackInvokedDispatcher

/** Erillinen näkymä säilyttää taustalla olevan laatikon tai tavaran muokkauksen. */
class AboutActivity : Activity() {
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { finish() }
        val ink = Color.rgb(30,48,43)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(244,246,242))
            setOnApplyWindowInsetsListener { view,insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(bars.left+dp(16),bars.top+dp(8),bars.right+dp(16),bars.bottom+dp(8)); insets
            }
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(Button(this).apply {
            text = "‹"; contentDescription = "Takaisin"; setTextColor(Color.rgb(23,107,89)); setOnClickListener { finish() }
        },LinearLayout.LayoutParams(dp(56),dp(52)))
        header.addView(TextView(this).apply {
            text = "Tietoja sovelluksesta"; textSize = 22f; setTextColor(ink); setTypeface(null,Typeface.BOLD)
        },LinearLayout.LayoutParams(0,-2,1f))
        root.addView(header)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8),dp(8),dp(8),dp(24)) }
        fun paragraph(value: String,heading: Boolean = false) {
            column.addView(TextView(this).apply {
                text = value; textSize = if (heading) 19f else 16f; setTextColor(ink)
                setPadding(0,dp(if (heading) 20 else 8),0,dp(4)); setTextIsSelectable(true)
                if (heading) { setTypeface(null,Typeface.BOLD); setAccessibilityHeading(true) }
            })
        }
        val info = packageManager.getPackageInfo(packageName,PackageManager.PackageInfoFlags.of(0L))
        paragraph("VarastoTasku",true)
        paragraph("Versio ${info.versionName} (koonti ${info.longVersionCode})")
        paragraph("VarastoTasku auttaa löytämään tavarat ja niiden säilytyspaikat kuvien, omien tunnisteiden ja haun avulla. Liitä tavarat laatikoihin ja anna laatikoille sijainnit.")
        paragraph("Tiedot puhelimessa",true)
        paragraph("Varastotiedot ja lisättyjen kuvien pienennetyt kopiot tallennetaan sovelluksen omaan tallennustilaan. Käyttö ei vaadi tiliä tai verkkoyhteyttä. Alkuperäisen galleriakuvan poistaminen ei poista sovelluksen kopiota.")
        paragraph("Tekijä",true)
        paragraph("Mikko Nurmesniemi")
        paragraph("Kehitetty OpenAI Codexin avustuksella.")
        paragraph("Palaute ja kehitysideat",true)
        paragraph("Onko mielessäsi parannus tai huomasitko ongelman? Lähetä palautetta ja auta kehittämään VarastoTaskua.")
        column.addView(Button(this).apply {
            text = "Lähetä palautetta"; isAllCaps = false; setTextColor(Color.rgb(23,107,89))
            setOnClickListener {
                val subject = "VarastoTasku – palaute (versio ${info.versionName}, koonti ${info.longVersionCode})"
                val intent = Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:varastotasku@gmail.com?subject="+Uri.encode(subject)))
                // Käyttäjä kirjoittaa ja lähettää viestin itse sähköpostisovelluksessa.
                try { startActivity(intent) }
                catch (_: ActivityNotFoundException) { Toast.makeText(this@AboutActivity,"Sähköpostisovellusta ei löytynyt. Voit kopioida osoitteen varastotasku@gmail.com.",Toast.LENGTH_LONG).show() }
            }
        },LinearLayout.LayoutParams(-1,-2))
        paragraph("varastotasku@gmail.com")
        paragraph("Tuetut puhelimet",true)
        paragraph("Android 13 tai uudempi.")
        root.addView(ScrollView(this).apply { addView(column) },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root); root.requestApplyInsets()
    }
}
