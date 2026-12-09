// Stand-alone JVM tests for the app's pure parsers (M3U, XMLTV, Xtream).
// Not part of the app build: it reads the real sources from ../../app and
// runs them against Robolectric's android-all jar (real Uri, JsonReader,
// XmlPullParser), so no Android SDK or device is needed.
//   cd audit/parser-tests && gradle test
plugins { kotlin("jvm") version "2.0.21" }
repositories { mavenCentral() }

val appData = file("../../app/src/main/java/com/cinemawall/launcher/data")
val synced = layout.buildDirectory.dir("app-src")

val syncAppSources by tasks.registering(Sync::class) {
    from(appData) { include("M3uParser.kt", "XmltvParser.kt", "Xtream.kt") }
    // Models.kt minus AppEntry, which needs Compose.
    from(appData) {
        include("Models.kt")
        filter { line -> if (line.startsWith("import androidx.compose") || line.startsWith("import android.content.Intent")) "" else line }
    }
    into(synced)
    doLast {
        val m = synced.get().file("Models.kt").asFile
        m.writeText(m.readText().substringBefore("data class AppEntry"))
    }
}
kotlin.sourceSets["main"].kotlin.srcDir(syncAppSources)

dependencies {
    implementation("org.robolectric:android-all:14-robolectric-10818077")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}
kotlin { jvmToolchain(21) }
tasks.test {
    useJUnit()
    testLogging { events("passed", "failed"); showStandardStreams = true }
}
