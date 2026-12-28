plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun fixerBuildConfigValue(name: String): String {
    val raw = System.getenv(name).orEmpty()
    return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

android {
    namespace = "com.shiva.nativeapp"
    compileSdk = 34
    buildToolsVersion = "34.0.4"

    defaultConfig {
        applicationId = "com.shiva.nativeapp"
        minSdk = 24
        targetSdk = 34
        versionCode = 6
        versionName = "1.0.1"
        buildConfigField("String", "FIXER_FIREBASE_API_KEY", fixerBuildConfigValue("FIXER_FIREBASE_API_KEY"))
        buildConfigField("String", "FIXER_FIREBASE_APP_ID", fixerBuildConfigValue("FIXER_FIREBASE_APP_ID"))
        buildConfigField("String", "FIXER_FIREBASE_PROJECT_ID", fixerBuildConfigValue("FIXER_FIREBASE_PROJECT_ID"))
        buildConfigField("String", "FIXER_FIREBASE_SENDER_ID", fixerBuildConfigValue("FIXER_FIREBASE_SENDER_ID"))
    }

    kotlinOptions { jvmTarget = "21" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("androidx.core:core:1.13.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Copy the debug APK to Android Downloads after a successful build.
val copyFixerApkToDownloads by tasks.registering {
    val apk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    inputs.file(apk)
    doLast {
        val source = apk.get().asFile
        if (!source.exists()) throw GradleException("Debug APK was not created.")
        val downloads = File("/storage/emulated/0/Download")
        if (downloads.exists() || downloads.mkdirs()) {
            source.copyTo(File(downloads, "FIXER.apk"), overwrite = true)
            println("APK copied to /storage/emulated/0/Download/FIXER.apk")
        } else {
            println("Android Downloads folder is unavailable; APK remains in Gradle outputs.")
        }
    }
}
tasks.matching { it.name == "assembleDebug" }.configureEach {
    finalizedBy(copyFixerApkToDownloads)
}
