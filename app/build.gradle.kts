import groovy.json.JsonSlurper
import java.util.Properties
plugins { id("com.android.application") }
val paths = JsonSlurper().parse(rootProject.file("tools/paths.json")) as Map<*, *>
val releaseSigningFile = file("${paths["ownToolsRoot"]}/signing/release.properties")
val releaseSigning = Properties().apply {
    if (releaseSigningFile.isFile) releaseSigningFile.inputStream().use(::load)
}
val uploadSigningFile = file("${paths["ownToolsRoot"]}/signing/upload.properties")
val uploadSigning = Properties().apply {
    if (uploadSigningFile.isFile) uploadSigningFile.inputStream().use(::load)
}
android {
    namespace = "fi.varastotasku"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    buildToolsVersion = "37.0.0"
    testOptions.unitTests.all {
        val testTemp = File(paths["buildRoot"].toString(),"local-tests/tmp").apply { mkdirs() }
        it.systemProperty("java.io.tmpdir",testTemp.absolutePath)
        it.systemProperty("varasto.testOutput", "${paths["buildRoot"]}/local-tests")
        it.systemProperty("maven.repo.local", "${paths["buildRoot"]}/robolectric-maven")
        it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }
    defaultConfig {
        applicationId = "fi.varastotasku"
        minSdk = 33
        targetSdk = 36
        versionCode = 21
        versionName = "1.20"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs.getByName("debug") { storeFile = file("${paths["ownToolsRoot"]}/android-user/development.keystore") }
    signingConfigs.create("production") {
        if (releaseSigningFile.isFile) {
            storeFile = file(releaseSigning.getProperty("storeFile"))
            storePassword = releaseSigning.getProperty("storePassword")
            keyAlias = releaseSigning.getProperty("keyAlias")
            keyPassword = releaseSigning.getProperty("keyPassword")
        }
    }
    signingConfigs.create("playUpload") {
        if (uploadSigningFile.isFile) {
            storeFile = file(uploadSigning.getProperty("storeFile"))
            storePassword = uploadSigning.getProperty("storePassword")
            keyAlias = uploadSigning.getProperty("keyAlias")
            keyPassword = uploadSigning.getProperty("keyPassword")
        }
    }
    buildTypes.getByName("debug") {
        applicationIdSuffix = ".debug"
        versionNameSuffix = "-debug"
        manifestPlaceholders["appLabel"] = "VarastoTasku Dev"
    }
    buildTypes.getByName("release") {
        // Sama varmenne kuin aiemmissa asennuksissa; ei debug-allekirjoituksen varavaihtoehtoa.
        signingConfig = signingConfigs.getByName("production")
        manifestPlaceholders["appLabel"] = "VarastoTasku"
        isMinifyEnabled = false
    }
    buildTypes.create("play") {
        initWith(buildTypes.getByName("release"))
        signingConfig = signingConfigs.getByName("playUpload")
        matchingFallbacks.add("release")
        isDebuggable = false
    }
}
dependencies {
    implementation("androidx.core:core:1.17.0")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
