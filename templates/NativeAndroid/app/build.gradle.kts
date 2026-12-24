plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.shiva.nativeapp"
    compileSdk = 34
    buildToolsVersion = "34.0.4"

    defaultConfig {
        applicationId = "com.shiva.nativeapp"
        minSdk = 23
        targetSdk = 34
        versionCode = 4
        versionName = "2.0"
    }

    kotlinOptions { jvmTarget = "21" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Copy the user's original launcher photo into Android resources before building.
val prepareOriginalLauncherIcon by tasks.registering {
    val photo = File("/storage/emulated/0/Download/SHIVA-ICON.webp")
    val icon = file("src/main/res/mipmap-nodpi/ic_launcher.webp")
    inputs.file(photo)
    outputs.file(icon)
    doLast {
        if (!photo.exists()) throw GradleException("Save SHIVA-ICON.webp in Android Downloads first.")
        icon.parentFile.mkdirs()
        photo.copyTo(icon, overwrite = true)
        println("Original photo installed as launcher icon.")
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(prepareOriginalLauncherIcon) }

// Copy a successful debug APK to Android Downloads.
val copyDebugApkToDownloads by tasks.registering {
    val apk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    inputs.file(apk)
    doLast {
        val source = apk.get().asFile
        if (!source.exists()) throw GradleException("Debug APK was not created.")
        val downloads = File("/storage/emulated/0/Download")
        if (!downloads.exists() && !downloads.mkdirs()) throw GradleException("Cannot access Android Downloads.")
        source.copyTo(File(downloads, "SHIVA-REBUILD.apk"), overwrite = true)
        println("APK copied to /storage/emulated/0/Download/SHIVA-REBUILD.apk")
    }
}
tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy(copyDebugApkToDownloads) }
