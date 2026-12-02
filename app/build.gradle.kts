plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}
android {
    namespace = "dev.danzel.paperdroid"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.danzel.paperdroid"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "1.1.0"
    }
    // Release signing is optional: set PAPERDROID_* as Gradle properties (~/.gradle/gradle.properties)
    // or environment variables (CI). Without them assembleRelease produces an unsigned APK.
    fun signingValue(name: String): String? =
        providers.gradleProperty(name).orElse(providers.environmentVariable(name)).orNull
    val storeFilePath = signingValue("PAPERDROID_STORE_FILE")
    signingConfigs {
        if (storeFilePath != null) {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = signingValue("PAPERDROID_STORE_PASSWORD")
                keyAlias = signingValue("PAPERDROID_KEY_ALIAS")
                keyPassword = signingValue("PAPERDROID_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // Per-app language in the system settings (Android 13+), generated from the values-* folders.
    androidResources { generateLocaleConfig = true }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":core:data"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.compose.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.process)
    implementation(libs.navigation.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.browser)
    implementation(libs.mlkit.docscanner)
    implementation(libs.biometric)
    implementation(libs.fragment)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.work.runtime)
    testImplementation(libs.junit)
}
