# VarastoTasku – Android-sovellus ja APK

[**Lataa uusin APK**](https://github.com/Tenuke/VarastoTasku-apk/releases/latest/download/VarastoTasku.apk) · [Julkaisut ja tarkistussummat](https://github.com/Tenuke/VarastoTasku-apk/releases/latest)

VarastoTasku auttaa löytämään tavarat, laatikot ja niiden säilytyspaikat omien kuvien ja tunnisteiden avulla. Sovellus toimii paikallisesti ilman tiliä tai verkkoyhteyttä. **Android 13 tai uudempi.**

## Asennus puhelimeen

1. Lataa `VarastoTasku.apk` yllä olevasta linkistä ja avaa se selaimen latauksista tai puhelimen Tiedostot-sovelluksesta.
2. Jos Android estää asennuksen, avaa ilmoituksesta **Asetukset** ja ota **Salli tästä lähteestä** käyttöön sille selaimelle tai tiedostosovellukselle, jolla avasit APK:n. Valikon nimi voi vaihdella puhelimittain.
3. Palaa APK:hon ja valitse **Asenna**. Jos VarastoTasku on jo puhelimessa, asenna päivityksenä. Älä poista vanhaa sovellusta, jotta varastosi tiedot säilyvät. Varmuuskopion voi tallentaa sovelluksen ZIP-toiminnolla ennen päivittämistä.
4. Voit poistaa asennusluvan jälkeenpäin kohdasta **Asetukset → Sovellukset → Erityiskäyttöoikeudet → Tuntemattomien sovellusten asentaminen**. Valitse sama selain tai tiedostosovellus.

[Googlen Android-ohje asennuslupaan](https://support.google.com/pixelphone/answer/7391672?hl=fi).

## Käyttö

Luo laatikko ja sen sijainti, lisää tavaroiden kuvat galleriasta tai kameralla ja anna tavaroille nimiä ja tunnisteita. Haku näyttää tavaran, laatikon ja nykyisen säilytyspaikan. Tavaran tunnisteita voi muokata myös laatikon sisältä.

Kuvista tehdään sovelluksen omat pienennetyt JPEG-kopiot; alkuperäisiä galleriakuvia ei muuteta. Varaston voi varmuuskopioida ja palauttaa ZIP-tiedostona. PDF- ja TXT-sisältöluettelot ovat luettavia yhteenvetoja. Varmuuskopio ei ole salattu. Sovelluksen Ohjeet-näkymässä on tarkemmat käyttöohjeet.

## Kehittäjälle

Tässä repositoriossa ovat version **1.20 (21)** lähdekoodi, resurssit ja testit sekä koontiskriptit. [KEHITTAJALLE.md](KEHITTAJALLE.md) kertoo koontiympäristön asetukset, kehitysversion valmistuksen ja tietojen käsittelyn tärkeät säännöt.

Lähdekoodi on julkaistu [MIT-lisenssillä](LICENSE). Julkinen lähdevedos aloittaa oman Git-historiansa. Julkaistavan APK:n alkuperäiseen lähdeversioon liittyvä tunniste on `7f9a090303299a4794fabf2f61e82306c0e9e8db`; sovelluksen lähdetiedostot on kopioitu siitä muuttamatta niitä. Tämän repon dokumentaatio ja työkalupolkujen oletukset on sovitettu julkista käyttöä varten.

APK:n käyttäjätiedot, varmuuskopiot ja allekirjoitusavaimet eivät kuulu tähän repositorioon. Google Play -julkaisua ei ole tehty.