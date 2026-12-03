import groovy.json.JsonSlurper

buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") }
}
plugins { id("com.android.application") version "9.5.3" apply false }
val paths = JsonSlurper().parse(file("tools/paths.json")) as Map<*, *>
allprojects {
    layout.buildDirectory.set(File(paths["buildRoot"].toString(), "current/" + if (path == ":") "root" else path.trim(':').replace(':', '/')))
}
