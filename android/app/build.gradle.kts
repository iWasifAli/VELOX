import java.net.URI
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.google.devtools.ksp")
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Public pin material only. Production signing secrets stay in the separate signing job.
val feedRepo = providers.environmentVariable("UPDATE_REPOSITORY").orElse("iWasifAli/VELOX").get()
val updatePem = providers.environmentVariable("UPDATE_PUBLIC_KEY_B64").orElse("").get()
val signerPin = providers.environmentVariable("ANDROID_SIGNER_SHA256").orElse("").get().lowercase()
require(feedRepo.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")) && feedRepo.substringAfter('/') !in setOf(".", ".."))
if (providers.environmentVariable("VELOX_REQUIRE_UPDATE_PINS").orNull == "true" ||
    updatePem.isNotEmpty() || signerPin.isNotEmpty()) {
    require(signerPin.matches(Regex("[0-9a-f]{64}"))) { "Missing or invalid ANDROID_SIGNER_SHA256" }
    require(updatePem.isNotEmpty()) { "Missing UPDATE_PUBLIC_KEY_B64" }
    val base64 = Base64.getDecoder()
    val pem = base64.decode(updatePem).toString(Charsets.US_ASCII).trim().lines()
    require(pem.first() == "-----BEGIN PUBLIC KEY-----" && pem.last() == "-----END PUBLIC KEY-----")
    val der = base64.decode(pem.drop(1).dropLast(1).joinToString(""))
    val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der)) as RSAPublicKey
    require(key.modulus.bitLength() in 2048..8192)
}

val panelOrigins = listOf("VELOX_API_ORIGIN", "VELOX_SITE_ORIGIN").associateWith {
    providers.environmentVariable(it).orElse("").get()
}
fun validOrigin(origin: String): Boolean {
    val uri = URI(origin)
    return uri.scheme == "https" && uri.host != null && uri.rawAuthority == uri.host &&
        uri.host.contains('.') && uri.host.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' } &&
        origin == "https://${uri.host}"
}
require(panelOrigins.values.all { it.isEmpty() } || panelOrigins.values.all(::validOrigin)) { "Set both VELOX_API_ORIGIN and VELOX_SITE_ORIGIN to canonical HTTPS origins or leave both empty" }

val provider = providers.environmentVariable("VELOX_SUPABASE_ORIGIN").orElse("").get()
val publicKey = providers.environmentVariable("VELOX_SUPABASE_PUBLISHABLE_KEY").orElse("").get()
require(provider.isEmpty() && publicKey.isEmpty() ||
    panelOrigins.values.all { it.isNotEmpty() } && validOrigin(provider) &&
    publicKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]{10,200}"))) {
    "Email login needs the panel origins, a Supabase HTTPS origin and a publishable key"
}

// A parked test install must never share production app data, receive a stable
// update or become a system Home candidate. No signing material enters Gradle.
val parkedPreview = providers.gradleProperty("parkedPreview").orNull == "true"
if (parkedPreview) require(updatePem.isEmpty() && signerPin.isEmpty() && provider.isEmpty() &&
    panelOrigins.values.all { it.isEmpty() } && providers.environmentVariable("VELOX_REQUIRE_UPDATE_PINS").orNull != "true") {
    "The parked preview is separate from production updates and connected accounts"
}

val previewAbi = providers.gradleProperty("previewAbi").orNull
require(previewAbi == null || (parkedPreview && previewAbi == "x86_64"))
val panelAbis = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

val garageAssets = layout.buildDirectory.dir("generated/garageAssets")
val bundleGarage by tasks.registering(Sync::class) {
    into(garageAssets)
    from(rootProject.file("../assets/vehicles")) {
        include("pakistan.json", "artwork.json", "plates.json", "plate-styles.json",
            "plate-type.json", "plates/*.png", "badges.json")
        into("garage")
    }
    from(rootProject.file("../web/site/public/models")) {
        include("*.webp", "*.glb")
        into("garage/models")
    }
}

// The development study pack is separate from published APKs. A local
// parked evaluation may opt in. CI and the stable launcher cannot opt in.
val emblemStudy = providers.gradleProperty("previewEmblems").orNull == "true"
require(!emblemStudy || (parkedPreview && !providers.environmentVariable("CI").isPresent &&
    !providers.environmentVariable("GITHUB_ACTIONS").isPresent)) {
    "Preview emblems are limited to a local parked evaluation"
}
val emblemAssets = layout.buildDirectory.dir("generated/emblemAssets")
val bundleEmblems by tasks.registering(Sync::class) {
    from(rootProject.file("../assets/vehicles/emblems")) { include("*.png") }
    into(emblemAssets.map { it.dir("garage/emblems") })
}

android {
    sourceSets.getByName("main").assets.srcDir(garageAssets)
    sourceSets.getByName("debug").assets.srcDir(emblemAssets)
    if (emblemStudy) sourceSets.getByName("release").assets.srcDir(emblemAssets)
    namespace = "work.velox.launcher"
    compileSdk = 35
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = if (parkedPreview) "work.velox.launcher.preview" else "work.velox.launcher"
        manifestPlaceholders["homeCategory"] = if (parkedPreview) "work.velox.launcher.preview.TEST"
            else "android.intent.category.HOME"
        buildConfigField("boolean", "PARKED_PREVIEW", parkedPreview.toString())
        val previewKey = if (parkedPreview) file("preview-public.b64").readText().trim() else ""
        buildConfigField("String", "PREVIEW_PUBLIC_KEY_B64", "\"$previewKey\"")
        buildConfigField("String", "UPDATE_REPOSITORY", "\"$feedRepo\"")
        buildConfigField("String", "UPDATE_PUBLIC_KEY_B64", "\"$updatePem\"")
        buildConfigField("String", "ANDROID_SIGNER_SHA256", "\"$signerPin\"")
        panelOrigins.forEach { (name, origin) -> buildConfigField("String", name, "\"$origin\"") }
        buildConfigField("String", "VELOX_SUPABASE_ORIGIN", "\"$provider\"")
        buildConfigField("String", "VELOX_SUPABASE_PUBLISHABLE_KEY", "\"$publicKey\"")
        minSdk = if (parkedPreview) 29 else 28
        targetSdk = 35
        versionCode = providers.gradleProperty("versionCode").orElse("1").get().toInt()
        versionName = providers.gradleProperty("versionName").orElse("0.0.1").get()
        ndk { abiFilters += if (previewAbi == null) panelAbis else setOf("x86_64") }
    }

    // Keep a single primary download within the feed limit. Android extracts its chosen ABI.
    packaging.jniLibs.useLegacyPackaging = previewAbi == null

    if (parkedPreview) {
        for (type in listOf("debug", "release")) {
            sourceSets.getByName(type).manifest.srcFile("src/parked/AndroidManifest.xml")
        }
    }

    testOptions.unitTests.isIncludeAndroidResources = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

tasks.named("preBuild") { dependsOn(bundleGarage, bundleEmblems) }

// The full Robolectric suite loads seven Android SDKs and native graphics in
// the same test worker. This heap setting has no effect on the installed APK.
tasks.withType<Test>().configureEach {
    if (name == "testDebugUnitTest") maxHeapSize = "1536m"
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    // Verify every packaged native library in tools/release/native.py before signing.
    implementation("com.alphacephei:vosk-android:0.3.75@aar")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    implementation("org.maplibre.gl:android-sdk:12.3.1")
    implementation("io.github.rallista:valhalla-mobile:0.3.1")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.datastore:datastore-preferences:1.1.4")
    implementation("androidx.work:work-runtime:2.10.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    // The newer 1.77 renderer requires compile SDK 37. Keep the Java bindings paired on SDK 35.
    implementation("com.google.android.filament:filament-android:1.70.0")
    implementation("com.google.android.filament:gltfio-android:1.70.0")
    testDebugImplementation("org.robolectric:robolectric:4.14.1")
    testDebugImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

// Export only the host test runtime. The journey and its HTTP adapter stay out of APKs.
tasks.register("backupTestClasspath") {
    val runtime = tasks.named<Test>("testDebugUnitTest").get().classpath
    dependsOn(runtime)
    val output = layout.buildDirectory.file("backup-test.classpath")
    doLast { output.get().asFile.writeText(runtime.asPath) }
}
