package fi.varastotasku

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.widget.*
import android.window.OnBackInvokedDispatcher

/** Paikallinen käyttöohje avautuu myös keskeneräisen muokkauksen päältä. */
class HelpActivity : Activity() {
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
            text = "Ohjeet"; textSize = 22f; setTextColor(ink); setTypeface(null,Typeface.BOLD)
        },LinearLayout.LayoutParams(0,-2,1f))
        root.addView(header)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8),dp(8),dp(8),dp(24)) }
        val scroll = ScrollView(this).apply { addView(column) }
        column.addView(TextView(this).apply {
            text = "Sisällysluettelo"; textSize = 19f; setTextColor(ink); setTypeface(null,Typeface.BOLD)
            setAccessibilityHeading(true); setPadding(0,dp(12),0,dp(6))
        })
        val contents = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(contents)
        fun section(heading: String,text: String) {
            val headingView = TextView(this).apply {
                this.text = heading; textSize = 19f; setTextColor(ink); setTypeface(null,Typeface.BOLD)
                setAccessibilityHeading(true); setPadding(0,dp(20),0,dp(6))
            }
            column.addView(headingView)
            contents.addView(Button(this,null,android.R.attr.borderlessButtonStyle).apply {
                this.text = heading; textSize = 16f; isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(Color.rgb(23,107,89))
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                minimumHeight = dp(48)
                setOnClickListener { scroll.smoothScrollTo(0,headingView.top) }
            },LinearLayout.LayoutParams(-1,-2))
            column.addView(TextView(this).apply {
                this.text = text; textSize = 16f; setTextColor(ink); setTextIsSelectable(true); setPadding(0,0,0,dp(8))
            })
        }
        section("Aloita laatikosta","Valitse etusivulla Uusi laatikko. Anna laatikolle nimi ja sijainti, esimerkiksi Laatikko 1 ja Kellarivarasto. Sijainti tarkoittaa säilytyspaikkaa, ei GPS-paikannusta. Voit lisätä laatikon oman kuvan galleriasta tai ottaa sen kameralla. Paina Tallenna laatikko.")
        section("Lisää tavaroiden kuvat","Avaa laatikko ja valitse Lisää tavarakuvia. Valitse galleriasta yksi tai useita kuvia tai ota uusi kuva. Laatikon oma kuva ja sen tavaroiden kuvat ovat eri asioita.")
        section("Anna tavaralle tunnisteet","Avaa tavaran kuva laatikon sisältä ja valitse Muokkaa tavaran tunnisteita ja tietoja. Kirjoita tunnisteet pilkuilla tai rivinvaihdoilla erotettuina, esimerkiksi talvihanskat, talvi. Voit antaa myös nimen ja selitteen. Tallenna tavara palauttaa samaan laatikkoon. Tunnisteita voi lisätä, muuttaa ja poistaa tästä samasta näkymästä.")
        section("Löydä tavara haulla","Kirjoita etusivun Hae varastosta -kenttään tavaran nimi, tunniste, laatikko tai sijainti. Myös sanan osa riittää, eikä kirjainkoolla ole merkitystä. Tuloksessa näkyvät tavara → laatikko → sijainti. Avaa tulos napauttamalla. Laatikon sijainnin muuttaminen päivittää sen tavaroiden hakutulokset.")
        section("Katsele ja suurenna","Avaa tavaran kuva napauttamalla. Suurenna nipistämällä tai kaksoisnapautuksella. Vaihda tavaraa Edellinen- ja Seuraava-painikkeilla tai pyyhkäisemällä kuvaa sivulle, kun kuva ei ole suurennettuna.")
        section("Siirrä tavara toiseen laatikkoon","Avaa tavara ja valitse Siirrä toiseen laatikkoon. Valitse kohde laatikkoluettelosta. Tavaran kuva, nimi, selite ja tunnisteet säilyvät. Tavara avautuu uudessa laatikossa. Luo ensin toinen laatikko, jos kohteita ei vielä ole. Käytä siirtoa irrottamisen sijasta, kun tavaran säilytyspaikka vaihtuu.")
        section("Irrota tavara tai poista laatikko","Irrota tavara tästä laatikosta pyytää vahvistuksen. Jos tavara on myös toisessa laatikossa, sen tiedot ja kuva säilyvät. Viimeisestä laatikosta irrotettaessa tavaran tiedot poistetaan ja käyttämätön kuvakopio siivotaan. Laatikon omana kuvana käytetty kopio säilytetään. Poista laatikko poistaa laatikon ja vain siihen kuuluvat tavarat samalla säännöllä. Alkuperäisiä galleriakuvia ei poisteta.")
        section("Peruuta poisto","Vain laatikon poiston vahvistamisen jälkeen sinulla on 10 sekuntia aikaa painaa Peruuta poisto. Tavaran tai tavarajoukon irrotus tehdään heti vahvistuksen jälkeen ilman perumisajastinta. Vasemmalla oleva vihreä Poista-painike tekee poiston heti. Tiedot, laatikkoliitokset ja kuvat säilyvät odotuksen ajan. Ajan päätyttyä poisto tehdään lopullisesti nykyisten poistosääntöjen mukaan. Odotus jatkuu näytön kiertämisestä ja taustalle siirtymisestä huolimatta. Jos sovelluksen prosessi sammuu ennen poiston aloittamista, poisto peruuntuu. Roskakoria ei ole. Varmuuskopiointi on käytettävissä odotuksen jälkeen.")
        section("Kuvat ja tietojen säilyminen","Lisätyistä galleria- ja kamerakuvista tallennetaan sovelluksen omat pienennetyt kopiot. Alkuperäisen galleriakuvan voi poistaa kopion valmistuttua ilman, että sovelluksen kuva katoaa. Sovellus toimii paikallisesti ilman tiliä tai verkkoyhteyttä. Sovelluksen poistaminen tai sen tietojen tyhjentäminen poistaa varastotiedot ja omat kuvakopiot. Tee varmuuskopio ennen puhelimen vaihtoa tai sovelluksen poistamista.")
        section("Varmuuskopio ja uusi puhelin","Avaa valikosta Varmuuskopiointi ja valitse Luo varmuuskopio. Valitse tiedostovalitsimessa tallennuspaikka. Yksi ZIP-tiedosto sisältää kaikki varastotiedot ja kuvat. Pakkaus ei käytä salausta tai salasanaa. Puhelimen vaihtoa varten tiedosto täytyy tallentaa paikkaan, josta saat sen uuteen puhelimeen, esimerkiksi siirrettävälle muistikortille, tietokoneelle tai pilvitallennukseen. Pelkkä kopio vanhan puhelimen sisäisessä muistissa ei riitä. Asenna VarastoTasku uuteen puhelimeen, avaa Varmuuskopiointi ja valitse Palauta varmuuskopio. Valitse ZIP-tiedosto. Sovellus tarkistaa tiedot ja kuvat sekä näyttää sisällön määrät. Vahvista vasta sitten nykyisen varaston korvaaminen. Palautus korvaa koko varaston eikä yhdistä tietoja. Voit perua ennen korvaamista. Muokkaus pitää tallentaa tai perua ennen varmuuskopiointia.")
        section("Lähetä varmuuskopio","Valitse Varmuuskopiointi-näkymässä Lähetä varmuuskopio. Sovellus luo tuoreen ZIP-kopion ja avaa Androidin kohdesovelluksen valinnan. Voit valita esimerkiksi OneDriven, jos sen sovellus on asennettu ja näkyy valikossa. Valitse tallennuskansio ja vahvista tallennus kohdesovelluksessa. Tiedostoa ei tarvitse ensin tallentaa ja etsiä puhelimen kansioista. Pelkkä lähetysvalikon avaaminen ei vielä tallenna kopiota pilveen.")
        section("Tunniste-ehdotukset","Kun muokkaat tavaran tai laatikon tunnisteita, kirjoita tunnisteen alku. Sovellus ehdottaa varastossa aiemmin käytettyjä tunnisteita. Valitse ehdotus tai kirjoita uusi tunniste vapaasti. Pilkku tai rivinvaihto aloittaa seuraavan tunnisteen. Tallenna muutokset tavaran tai laatikon omalla tallennuspainikkeella.")
        section("Laatikot sijainneittain","Etusivu ryhmittelee laatikot niiden sijaintien alle. Ryhmät ja niiden laatikot ovat aakkosjärjestyksessä. Sijainti puuttuu -ryhmä on viimeisenä. Muuta laatikon sijaintia sen tiedoista, niin laatikko siirtyy oikeaan ryhmään. Haku toimii edelleen kaikkien sijaintien yli.")
        section("Varmuuskopioiden ajankohdat","Varmuuskopiointi näyttää viimeisimmän onnistuneesti tiedostoon tallennetun kopion ajankohdan. Lähetykseen luodun kopion ajankohta näkyy erikseen: se kertoo kopion valmistumisesta, ei kohdesovelluksen pilvitallennuksen onnistumisesta. Ajankohdat säilyvät sovelluksen sulkemisen yli. Aiemmissa versioissa tehtyjen kopioiden ajankohtia ei ole kirjattu.")
        section("Varmuuskopion ajantasaisuus","Varmuuskopiointi näyttää erikseen, vastaavatko viimeisin tiedostoon tallennettu kopio ja lähetykseen valmisteltu kopio nykyistä varastoa. Vertailu huomioi laatikot, tavarat, tekstit, liitokset, tavaroiden järjestyksen ja kuvien sisällön. Jos muutat varastoa, näkymä kertoo kopion jälkeen tehdyistä muutoksista. Jos palautat täsmälleen saman sisällön, kopio vastaa jälleen varastoa. Kuvien tarkistus tehdään taustalla; siihen asti tai kuvan lukuvirheen yhteydessä ajantasaisuutta ei vahvisteta. Ennen tätä ominaisuutta luotujen kopioiden ajantasaisuus ei ole tiedossa. Lähetyskopion ajantasaisuus ei vahvista kohdesovelluksen tallennusta.")
        section("Siirrä tai irrota useita tavaroita","Avaa laatikko ja valitse Valitse useita tavaroita. Merkitse tavarat valintaruuduista tai kuvia napauttamalla. Valitse kaikki merkitsee koko laatikon sisällön. Valittujen määrä näkyy näkymän yläosassa. Siirrä valitut toiseen laatikkoon pyytää valitsemaan kohteen ja vahvistamaan määrän sekä kohteen. Tavaroiden tiedot, tunnisteet ja kuvat säilyvät. Kohteessa jo oleva tavara ei saa kaksoisliitosta. Uudet liitokset lisätään kohteen loppuun lähtölaatikon järjestyksessä. Irrota valitut tästä laatikosta näyttää, moneltako tavaralta poistuu viimeinen laatikkoliitos: näiden tiedot ja käyttämättömät omat kuvat poistetaan. Muissa laatikoissa olevat tavarat ja kansikuvina käytetyt kuvat säilyvät. Irrotus tehdään heti vahvistuksen jälkeen ilman perumisajastinta. Joukon siirto tai irrotus tehdään kokonaan tai ei lainkaan. Lopeta valinta tai Takaisin palaa laatikon normaaliin näkymään. Valinnat säilyvät näytön uudelleenluonnissa.")
        section("Liitä tavara nykyisestä varastosta","Avaa kohdelaatikko ja valitse Liitä olemassa oleva tavara varastosta. Hae tavaran nimellä, tunnisteella, selitteellä, nykyisellä laatikolla tai sijainnilla. Luettelossa näkyvät tavaran kuva, nimi, tunnisteet ja nykyiset laatikot sijainteineen. Kohdelaatikkoon jo liitetyt tavarat eivät näy valinnassa. Napauta tavaraa ja vahvista Liitä tähän laatikkoon. Liittäminen käyttää samaa tavaraa ja kuvakopiota sekä säilyttää aiemmat laatikkoliitokset. Tavaran tietojen myöhemmät muutokset näkyvät kaikissa sen laatikoissa. Alkuperäistä galleriakuvaa ei tarvita. Jos haluat poistaa myös lähtölaatikon liitoksen, käytä Siirrä toiseen laatikkoon -toimintoa. Takaisin palaa kohdelaatikkoon liittämättä mitään.")
        section("Sisältöluettelo PDF:nä tai TXT:nä","Valitse kolmen pisteen valikosta Sisältöluettelo (PDF / TXT). Laatikon tai tavaran sisältä avatessa kyseinen laatikko on valmiiksi valittu. Valitse yksi tai useita laatikoita tai Valitse kaikki laatikot. Valitse PDF - kuvat ja teksti, PDF - pelkkä teksti tai TXT - tekstitiedosto, ja paina Tallenna luettelo. TXT sisältää samat tekstit kuin kuvaton PDF, UTF-8-muodossa. TXT-vienti ei lue kuvia. Esikatsele avaa valitun luettelon puhelimen PDF- tai tekstikatselimessa ennen tallennusta. Esikatselu vaatii sopivan katselusovelluksen eikä tallenna tiedostoa valitsemaasi kohteeseen; käytä siihen Tallenna luettelo -painiketta. Valitse Androidin tiedostovalitsimessa tallennuspaikka. A4-luettelo sisältää laatikoiden nimet, sijainnit ja tunnisteet sekä tavaroiden nimet, tunnisteet ja selitteet. Kuvallisessa versiossa ovat myös laatikoiden ja tavaroiden kuvat. Puuttuva kuva merkitään tekstiin. Pelkkä tekstiversio ei tarvitse kuvia. Jokainen laatikko alkaa uudelta sivulta, ja pitkä sisältö jatkuu seuraaville sivuille. Voit avata ja tulostaa tallennetun tiedoston puhelimen PDF-sovelluksessa. PDF ja TXT ovat luettavia yhteenvetoja; ne eivät korvaa varaston palautettavaa ZIP-varmuuskopiota.")
        section("Palaute ja kehitysideat","Avaa kolmen pisteen valikosta Tietoja sovelluksesta ja valitse Lähetä palautetta. Voit myös kirjoittaa osoitteeseen varastotasku@gmail.com.")
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root); root.requestApplyInsets()
    }
}
