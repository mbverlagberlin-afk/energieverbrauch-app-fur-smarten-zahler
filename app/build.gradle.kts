import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Der Schlüssel liegt nur lokal (nicht im Repository). Ohne ihn lassen sich installierte Apps nicht aktualisieren.
val keyProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// 1.3.0 ergibt für den Play Store den Versionscode 10300
fun playCode(v: String) = v.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10000 + b * 100 + c }

val play = project.hasProperty("play")

android {
    namespace = "de.onemultimedia.oneenergie"
    compileSdk = 36
    defaultConfig {
        applicationId = "de.onemultimedia.oneenergie"
        minSdk = 26
        targetSdk = if (play) 36 else 35 // Google Play verlangt 36
        versionCode = (findProperty("appVersionCode") as String? ?: "14").toInt()
        versionName = findProperty("appVersionName") as String? ?: "1.7.1"
        // Für Tests lässt sich eine eigene Adresse setzen: -PupdateApi=http://…
        val api = findProperty("updateApi") as String? ?: "https://raw.githubusercontent.com/mbverlagberlin-afk/energieverbrauch-app-fur-smarten-zahler/updates/latest.json"
        buildConfigField("String", "UPDATE_API", "\"$api\"")
        val account = findProperty("accountApi") as String? ?: "https://oneberlinmedia.de/wp-json/zaehlerheld/v1"
        buildConfigField("String", "ACCOUNT_API", "\"$account\"")
        buildConfigField("boolean", "PLAY", "$play")
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    // gradle bundleRelease -Pplay baut die Fassung für den Play Store
    sourceSets.getByName("main").java.srcDir(if (play) "src/play/java" else "src/web/java")
    if (!play) for (t in listOf("debug", "release")) sourceSets.getByName(t).manifest.srcFile("src/web/AndroidManifest.xml")

    if (!play) sourceSets.getByName("test").java.srcDir("src/testWeb/java")
    if (play) defaultConfig.versionCode = playCode(defaultConfig.versionName!!)
    buildFeatures { compose = true; buildConfig = true }
    if (keyProps.containsKey("password")) {
        signingConfigs.create("release") {
            storeFile = rootProject.file("release.keystore")
            storePassword = keyProps.getProperty("password")
            keyAlias = "oneenergie"
            keyPassword = keyProps.getProperty("password")
        }
    }
    signingConfigs.create("play") {
        // Eigener Hochlade-Schlüssel für die Play Console, liegt nie im Repository
        val p = Properties().apply { rootProject.file("play-key.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        if (p.isNotEmpty()) {
            storeFile = rootProject.file(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (play) signingConfigs.getByName("play").takeIf { it.storeFile != null } else signingConfigs.findByName("release")
        }
        // Emulatoren laufen auf x86_64, Handys nicht.
        debug { ndk { abiFilters += "x86_64" } }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // Testklassen laufen nebeneinander, das spart Zeit
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3) } } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    if (play) implementation("com.google.android.play:app-update:2.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

tasks.withType<Test>().configureEach {
    maxParallelForks = 2
    systemProperty("robolectric.graphicsMode", "NATIVE")
    systemProperty("user.timezone", "Europe/Berlin")
    providers.gradleProperty("robolectricRepo").orNull?.let { systemProperty("robolectric.dependency.repo.url", it) }
}
