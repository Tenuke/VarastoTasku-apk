<# Valmistaa Play-AAB:n ja release-APK:n sekä päivittää yhdistetyn puhelimen oletuksena. #>
param([switch]$NoInstall,[switch]$IncludeDebug,[string]$DeviceSerial)
$ErrorActionPreference = 'Stop'
$paths = Get-Content -Raw (Join-Path $PSScriptRoot 'paths.json') | ConvertFrom-Json
if (!(Test-Path -LiteralPath (Join-Path $paths.ownToolsRoot 'signing/release.properties'))) { throw 'Julkaisuavaimen asetukset puuttuvat. Debug-avainta ei käytetä varavaihtoehtona.' }
if (!(Test-Path -LiteralPath (Join-Path $paths.ownToolsRoot 'signing/upload.properties'))) { throw 'Google Play -latausavaimen asetukset puuttuvat.' }
if (!(Test-Path -LiteralPath $paths.bundletoolJar)) { throw 'Bundletool puuttuu tools/paths.json-polusta.' }
if ((Get-FileHash -LiteralPath $paths.bundletoolJar -Algorithm SHA256).Hash.ToLowerInvariant() -ne 'a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29') { throw 'Bundletool ei vastaa tarkistettua versiota 1.18.3.' }
$java = Join-Path $paths.toolsRoot 'jdk/jdk-17.0.20.1+1/bin/java.exe'
$keytool = Join-Path $paths.toolsRoot 'jdk/jdk-17.0.20.1+1/bin/keytool.exe'
$jarsigner = Join-Path $paths.toolsRoot 'jdk/jdk-17.0.20.1+1/bin/jarsigner.exe'
$aapt = Join-Path $paths.toolsRoot 'android-sdk/build-tools/37.0.0/aapt2.exe'
$apksigner = Join-Path $paths.toolsRoot 'android-sdk/build-tools/37.0.0/lib/apksigner.jar'
$adb = Join-Path $paths.toolsRoot 'android-sdk/platform-tools/adb.exe'
# Julkinen varmennejälki: päivitysyhteensopivuus nykyisiin puhelinasennuksiin.
$expectedCertificate = 'fea20ab4f4403388f4e408b28314e39d9450cbaa921547e312d8af5e7e271dd4'
$expectedUploadCertificate = '1c35ccf65da3d01c48b3f82debbdfd3900b686872a52a4ce69ceacaf65f38c2e'
$tasks = @('--offline', ':app:assembleRelease', ':app:bundlePlay')
if ($IncludeDebug) { $tasks += ':app:assembleDebug' }
& (Join-Path $PSScriptRoot 'gradle.ps1') @tasks
if ($LASTEXITCODE -ne 0) { throw 'Julkaisupakettien koonti epäonnistui.' }
$apkRoot = Join-Path $paths.buildRoot 'current/app/outputs/apk/release'
$metadata = Get-Content -Raw (Join-Path $apkRoot 'output-metadata.json') | ConvertFrom-Json
$version = $metadata.elements[0].versionName
$versionCode = $metadata.elements[0].versionCode
if ($version -notmatch '^\d+\.\d+$') { throw 'Versionumero ei sovellu tiedostonimeen.' }
$apkSource = Join-Path $apkRoot $metadata.elements[0].outputFile
$bundleSource = Join-Path $paths.buildRoot 'current/app/outputs/bundle/play/app-play.aab'
$badging = (& $aapt dump badging $apkSource) -join "`n"
if ($LASTEXITCODE -ne 0 -or $badging -notmatch "package: name='fi.varastotasku' versionCode='$versionCode' versionName='$version'" -or $badging -match 'application-debuggable') { throw 'APK ei ole odotettu release-versio.' }
$apkCertificate = (& $java -jar $apksigner verify --print-certs $apkSource) -join "`n"
if ($LASTEXITCODE -ne 0 -or $apkCertificate -notmatch "certificate SHA-256 digest: $expectedCertificate") { throw 'APK:n allekirjoitus ei vastaa pysyvää julkaisuavainta.' }
$jarVerification = (& $jarsigner '-J-Duser.language=en' '-J-Duser.country=US' -verify $bundleSource 2>&1) -join "`n"
if ($LASTEXITCODE -ne 0 -or $jarVerification -notmatch 'jar verified\.') { throw 'AAB:n allekirjoitus ei kelpaa.' }
$bundleCertificate = (& $keytool '-J-Duser.language=en' -printcert -jarfile $bundleSource) -join "`n"
if ($LASTEXITCODE -ne 0) { throw 'AAB-varmennetta ei voitu lukea.' }
$certificateMatch = [Regex]::Match($bundleCertificate,'SHA256:\s*([A-Fa-f0-9:]+)')
if (!$certificateMatch.Success -or $certificateMatch.Groups[1].Value.Replace(':','').ToLowerInvariant() -ne $expectedUploadCertificate) { throw 'AAB ei käytä odotettua Play-latausavainta.' }
& $java -jar $paths.bundletoolJar validate "--bundle=$bundleSource"
if ($LASTEXITCODE -ne 0) { throw 'Bundletool hylkäsi AAB:n.' }
$manifestText = (& $java -jar $paths.bundletoolJar dump manifest "--bundle=$bundleSource") -join "`n"
if ($LASTEXITCODE -ne 0) { throw 'AAB-manifestia ei voitu lukea.' }
[xml]$manifest = $manifestText
$ns = 'http://schemas.android.com/apk/res/android'
if ($manifest.manifest.package -ne 'fi.varastotasku' -or $manifest.manifest.GetAttribute('versionCode',$ns) -ne "$versionCode" -or $manifest.manifest.GetAttribute('versionName',$ns) -ne $version -or $manifest.manifest.application.GetAttribute('debuggable',$ns) -eq 'true') { throw 'AAB:n tunnus, versio tai kehitystila ei vastaa release-APK:ta.' }
if ([int]$manifest.manifest.'uses-sdk'.GetAttribute('targetSdkVersion',$ns) -lt 36) { throw 'Play-paketin target SDK alittaa tarkistetun API 36 -vaatimuksen.' }
$destination = Join-Path $paths.buildRoot "releases/$version"
New-Item -ItemType Directory -Force $destination | Out-Null
$artifacts = @(@{Source=$apkSource;Name="VarastoTasku-$version.apk"},@{Source=$bundleSource;Name="VarastoTasku-$version.aab"})
if ($IncludeDebug) {
    $debugSource = Join-Path $paths.buildRoot 'current/app/outputs/apk/debug/app-debug.apk'
    $debugBadging = (& $aapt dump badging $debugSource) -join "`n"
    if ($LASTEXITCODE -ne 0 -or $debugBadging -notmatch "name='fi.varastotasku.debug'" -or $debugBadging -notmatch 'application-debuggable') { throw 'Kehitys-APK ei ole erillinen debug-sovellus.' }
    & $java -jar $apksigner verify $debugSource
    if ($LASTEXITCODE -ne 0) { throw 'Debug-APK:n allekirjoitus ei kelpaa.' }
    $artifacts += @{Source=$debugSource;Name="VarastoTasku-$version-debug.apk"}
}
$checksums = foreach ($artifact in $artifacts) {
    $file = Join-Path $destination $artifact.Name
    Copy-Item -LiteralPath $artifact.Source -Destination $file
    $hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
    [IO.File]::WriteAllText("$file.sha256", "$hash  $($artifact.Name)`n", [Text.UTF8Encoding]::new($false))
    [pscustomobject]@{File=$artifact.Name;SHA256=$hash;Bytes=(Get-Item $file).Length}
    Write-Host $file
}
[pscustomobject]@{Version=$version;VersionCode=$versionCode;ApplicationId='fi.varastotasku';CertificateSHA256=$expectedCertificate;UploadCertificateSHA256=$expectedUploadCertificate;Artifacts=@($checksums)} | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $destination 'release-info.json') -Encoding utf8
if (!$NoInstall) {
    $devicesOutput = & $adb devices
    if ($LASTEXITCODE -ne 0) { throw 'Puhelinyhteyden tarkistus epäonnistui.' }
    $devices = @($devicesOutput | ForEach-Object { if ($_ -match '^(\S+)\s+device\s*$') { $Matches[1] } })
    if ($DeviceSerial) {
        if ($DeviceSerial -notin $devices) { throw 'Valittu puhelin ei ole yhdistetty ja hyväksytty.' }
    } elseif ($devices.Count -eq 1) { $DeviceSerial = $devices[0] }
    elseif ($devices.Count -gt 1) { throw 'Useita puhelimia: anna -DeviceSerial. Paketit valmistettiin, mutta asennusta ei tehty.' }
    else { Write-Warning 'AAB ja release-APK valmistettu. Puhelinta ei ole yhdistetty; asennusta ei tehty.'; return }
    & $adb -s $DeviceSerial install -r (Join-Path $destination "VarastoTasku-$version.apk")
    if ($LASTEXITCODE -ne 0) { throw 'Päivitysasennus epäonnistui. Sovellusta ei poisteta eikä tietoja tyhjennetä.' }
    $installed = (& $adb -s $DeviceSerial shell dumpsys package fi.varastotasku) -join "`n"
    if ($LASTEXITCODE -ne 0 -or $installed -notmatch "versionCode=$versionCode\s" -or $installed -notmatch "versionName=$([Regex]::Escape($version))(\s|$)") { throw 'Puhelimen version varmistus epäonnistui.' }
    Write-Output "Release $version ($versionCode) asennettu päivityksenä. Puhelintestejä ei ajettu."
}
