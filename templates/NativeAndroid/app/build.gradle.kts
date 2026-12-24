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
        versionCode = 2
        versionName = "1.1"
    }

    kotlinOptions {
        jvmTarget = "21"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// After every successful debug APK build, place the installable APK in Android Downloads.
// One-time: save the original photo from this chat as SHIVA-ICON.webp in Android Downloads.
val prepareOriginalLauncherIcon by tasks.registering {
    val photo = File("/storage/emulated/0/Download/SHIVA-ICON.webp")
    val icon = file("src/main/res/mipmap-nodpi/ic_launcher.webp")
    inputs.file(photo)
    outputs.file(icon)
    doLast {
        if (!photo.exists()) {
            throw GradleException("Save the original photo as SHIVA-ICON.webp in /storage/emulated/0/Download, then build again.")
        }
        icon.parentFile.mkdirs()
        photo.copyTo(icon, overwrite = true)
        println("Original photo installed as launcher icon.")
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(prepareOriginalLauncherIcon)
}

val copyDebugApkToDownloads by tasks.registering {
    val apk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
    inputs.file(apk)
    doLast {
        val source = apk.get().asFile
        if (!source.exists()) {
            throw GradleException("Debug APK was not created: ${source.absolutePath}")
        }
        val downloads = File("/storage/emulated/0/Download")
        if (!downloads.exists() && !downloads.mkdirs()) {
            throw GradleException("Cannot access Android Downloads. Run termux-setup-storage and allow storage access.")
        }
        val destination = File(downloads, "SHIVA-REBUILD.apk")
        source.copyTo(destination, overwrite = true)
        println("APK copied automatically to: ${destination.absolutePath}")
    }
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
    finalizedBy(copyDebugApkToDownloads)
}
