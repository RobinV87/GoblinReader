plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }
android {
 namespace = "online.goblin.reader"
 compileSdk = 35
 defaultConfig { applicationId = "online.goblin.reader"; minSdk = 26; targetSdk = 35; versionCode = 82; versionName = "0.1.0-beta.17"; resValue("string", "bookgoblin_peer_pin", providers.environmentVariable("BOOKGOBLIN_PEER_PIN").orElse("unconfigured").get()); testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
 signingConfigs {
  if (System.getenv("READER_KEYSTORE") != null) create("distribution") {
   storeFile = file(System.getenv("READER_KEYSTORE"))
   storePassword = System.getenv("READER_STORE_PASSWORD")
   keyAlias = System.getenv("READER_KEY_ALIAS")
   keyPassword = System.getenv("READER_KEY_PASSWORD")
  }
 }
 buildTypes { release { signingConfigs.findByName("distribution")?.let { signingConfig = it } } }
 buildFeatures { compose = true }
 // JVM OSGi metadata is not used by Android; both bcprov and jspecify ship this path.
 packaging { resources { excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF" } }
 compileOptions { isCoreLibraryDesugaringEnabled = true; sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies {
 implementation("com.google.mlkit:translate:17.0.3")
 implementation("com.github.junrar:junrar:7.6.1")
 // Minimum patched transitive dependencies identified by GoblinGuard OSV.
 constraints {
  implementation("com.google.guava:guava:33.7.2-android") { because("GHSA-xxph-c9ww-hj94") }
  implementation("org.jsoup:jsoup:1.23.2") { because("GHSA-65r4-943x-97jj and GHSA-pmhh-3w7g-xqp8") }
  implementation("com.squareup.okhttp3:okhttp:4.12.0") { because("Certificate validation fixes; align with GoblinEngine") }
  implementation("com.squareup.okio:okio:3.6.0") { because("GHSA-w33c-445m-f8w7; align with OkHttp 4.12") }
 }
 implementation("com.hierynomus:smbj:0.13.0")
 // Match the patched provider in GoblinEngine, including standalone builds.
 implementation("org.bouncycastle:bcprov-jdk18on:1.85")
 if (providers.gradleProperty("goblinEnginePilot").orNull == "true") implementation("com.goblinengine:goblinengine-android:0.4.0-alpha.15")
 else implementation("com.fasterxml.jackson.core:jackson-core:2.18.11")
 coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
 implementation("androidx.activity:activity-compose:1.9.3")
 implementation("androidx.compose.material3:material3:1.3.1")
 implementation("androidx.fragment:fragment-ktx:1.8.7")
 implementation("org.readium.kotlin-toolkit:readium-navigator:3.1.2")
 implementation("org.readium.kotlin-toolkit:readium-streamer:3.1.2")
 testImplementation("junit:junit:4.13.2")
 testImplementation("org.json:json:20240303")
 androidTestImplementation("androidx.test.ext:junit:1.2.1")
 androidTestImplementation("androidx.test:runner:1.6.2")
 androidTestImplementation("androidx.compose.ui:ui-test-junit4:1.7.5")
 debugImplementation("androidx.compose.ui:ui-test-manifest:1.7.5")
}
android.sourceSets.getByName("main").java.srcDir(
    if (providers.gradleProperty("goblinEnginePilot").orNull == "true") "src/engineSync/java" else "src/legacySync/java"
)
if (providers.gradleProperty("goblinEnginePilot").orNull == "true") {
    android.sourceSets.getByName("test").java.srcDir("src/engineSyncTest/kotlin")
}
