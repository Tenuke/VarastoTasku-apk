# Kehittäjälle

## Koonti omalla koneella

Projekti on itsenäinen Kotlin/Android-sovellus. KuvaTaskun lähdekoodia tai asennusta ei tarvita. Koonti käyttää JDK 17:ää, Gradle 9.7.0:aa, Android Gradle Plugin 9.5.3:a ja Kotlin 2.4.21:tä. Android SDK:sta tarvitaan compile SDK 37.1 ja Build Tools 37.0.0. Sovellus tukee Android 13:a (API 33) ja uudempia, target SDK on 36. Gradle wrapper ei ole mukana; Gradle asennetaan erikseen.

1. Kloonaa tai forkkaa repo.
2. Asenna yllä mainitut työkalut. Ensimmäinen koonti tarvitsee verkkoyhteyden Google Mavenin ja Maven Centralin riippuvuuksille.
3. Muokkaa `tools/paths.json` omaan ympäristöösi. `toolsRoot` on työkalujen juurihakemisto, `ownToolsRoot` omien avainten ja työkalujen hakemisto ja `buildRoot` tulosten sekä välimuistien hakemisto. Käytä absoluuttisia polkuja lähdepuun ulkopuolelle. Esimerkin D:-polut eivät edellytä alkuperäisen kehittäjän tiedostoja.
4. Aseta JDK 17:n `bin` ja Gradlen `bin` PATHiin sekä `JAVA_HOME` ja `ANDROID_HOME` omiin asennuksiisi.
5. Luo oma kehitysavain seuraavan esimerkin mukaan. Esimerkin hakemiston pitää vastata `ownToolsRoot`-arvoa:

```powershell
New-Item -ItemType Directory -Force D:/DevTools/VarastoTasku/android-user
keytool -genkeypair -keystore D:/DevTools/VarastoTasku/android-user/development.keystore -storepass android -keypass android -alias AndroidDebugKey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
gradle :app:assembleDebug
```

Kehitysversion tulos on `<buildRoot>/current/app/outputs/apk/debug/app-debug.apk`. Sen sovellustunnus on `fi.varastotasku.debug` ja nimi **VarastoTasku Dev**. Asenna tarvittaessa erikseen komennolla `adb install -r <APK:n polku>`. Koonti ei tässä komennossa asenna sovellusta eikä suorita puhelinkokeita.

Jos käytät `tools/gradle.ps1`-ajuria, sen hakemistorakenne on `<toolsRoot>/jdk/jdk-17.0.20.1+1`, `<toolsRoot>/gradle-9.7.0` ja `<toolsRoot>/android-sdk`. Voit myös käyttää yllä kuvattua suoraa Gradle-komentoa muiden JDK 17 -asennuspolkujen kanssa. Android Studioon tuotaessa samat polut ja JDK on asetettava ensin.

## Allekirjoitus ja oman forkin jakelu

Alkuperäisiä julkaisuavaimia ei jaeta. Dev-version valmistus ei tarvitse production- tai Play-avaimia. Omalla avaimella allekirjoitettua APK:ta ei voi asentaa alkuperäisen VarastoTaskun päivitykseksi. Käytä omassa jaeltavassa forkissa omaa sovellustunnusta, nimeä ja avaimia.

Release-APK käyttää `production`-allekirjoitusasetusta ja Play-AAB `playUpload`-asetusta. Asetustiedostot ovat `<ownToolsRoot>/signing/release.properties` ja `upload.properties`, joissa avaimet ovat `storeFile`, `storePassword`, `keyAlias` ja `keyPassword`. Älä versionhallinnoi niitä tai avainsäilöjä.

`tools/package.ps1` on alkuperäisen ylläpitäjän julkaisuprosessi: se tarkistaa kiinteät julkisten varmenteiden sormenjäljet, tarvitsee molemmat yksityiset avaimet ja bundletool 1.18.3:n sekä asentaa oletuksena release-APK:n puhelimeen. Se ei ole forkin ensimmäinen koontikomento. Oman julkaisuprosessin on käytettävä omia avaimia ja vastaavia varmenneodotuksia. Debug-avaimeen ei pudota automaattisesti. AAB:ta ei voi asentaa suoraan puhelimeen.

## Olennaiset tiedostot ja tietojen säilyminen

- `Inventory.kt`: paikallinen tietokanta, laatikot, tavarat ja liitokset. Usean tavaran siirto tai irrotus tehdään yhdessä transaktiossa. Siirto säilyttää tavaran identiteetin ja kuvat sekä välttää kaksoisliitokset.
- `Photos.kt`, `LocalPhotos.kt`, `PhotoImports.kt`: omat JPEG-kopiot (pitkä sivu enintään 1600 px, laatu 70). Alkuperäisiä galleriakuvia ei muuteta tai poisteta.
- `PendingDeletion.kt`: vain laatikon poistossa on 10 sekunnin perumisaika; Poista ohittaa odotuksen. Prosessin katkeaminen ennen poistotransaktiota peruu odottavan poiston. Tavaran irrotus tehdään heti vahvistuksesta. Viimeisen laatikkoliitoksen poisto poistaa tavaran; vain käyttämättömät omat kuvat siivotaan. Kansikuvatkin lasketaan käytöksi. Fyysinen siivous tapahtuu tietokantatransaktion jälkeen, epäonnistumiset jonotetaan.
- `BackupArchive.kt` ja `BackupJobs.kt`: ZIP sisältää JSONin ja käytössä olevat kuvat. Palautus tarkistaa kaiken ennen korvaamisvahvistusta, nimeää kuvat uudelleen ja vaihtaa tiedot yhdessä transaktiossa. Virhe ei saa tyhjentää nykyistä varastoa.
- `InventoryPdf.kt`, `PdfContents.kt`, `InventoryText.kt`: PDF/TXT ovat sisältöluetteloita, eivät palautettavia varmuuskopioita. Tekstimuotoinen vienti ei lue kuvia.
- `MainActivity.kt` ja `HelpActivity.kt`: käyttöliittymä ja sovelluksen omat käyttöohjeet.

Automaattista pilvisynkronointia tai omaa OneDrive-yhteyttä ei ole. Lähetä varmuuskopio valmistelee ZIPin Androidin jakovalikkoon; tämä ei vahvista kohdesovelluksen pilvitallennusta. Sovellustietoja ei pidä tyhjentää testauksen tai päivityksen yhteydessä. Käytä kehitysversiota ja keinotekoista testiaineistoa.

## Testit ja tämän julkaisun varmennus

Paikalliset testit ovat `app/src/test`-hakemistossa ja laitetestit `app/src/androidTest`-hakemistossa. Esimerkiksi kohdennettu paikallistesti:

```powershell
gradle :app:testDebugUnitTest --tests fi.varastotasku.InventorySearchTest
```

Laitetestit käyttävät erillistä Dev-sovellusta. Suunnittele ne erikseen ja vältä oikeaa käyttäjädataa. Tämä lähdejulkaisu ei tarkoita koko testisarjan läpäisyä.

Julkaistava 1.20 (21) release-APK ja saman version Play-AAB on aiemmin koottu ja allekirjoitukset tarkistettu. Release-APK on aiemmin asennettu päivityksenä alkuperäiseen testipuhelimeen. Julkista repoa tehtäessä tarkistetaan APK:n sovellustunnus, versio, kehitystilan puuttuminen, allekirjoitus ja SHA-256. Uutta puhelinasennusta tai toiminnallista puhelinkoetta ei tässä tehdä. Ohjeiden sisällysluettelon ja päivitetyn paluunavigoinnin laitevarmennus on vielä tekemättä. Google Play -hyväksyntää ei ole.