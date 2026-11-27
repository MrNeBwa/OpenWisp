import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

fun signingProp(propKey: String, vararg envKeys: String): String? {
    val fromFile = keystoreProps.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
    if (fromFile != null) return fromFile
    for (envKey in envKeys) {
        val fromEnv = System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }
        if (fromEnv != null) return fromEnv
    }
    return null
}

val releaseStorePath = signingProp("storeFile", "OPENWISP_STORE_FILE")
val releaseStoreFile = releaseStorePath?.let { path ->
    if (File(path).isAbsolute) {
        File(path)
    } else {
        rootProject.file(path).takeIf { it.exists() }
            ?: file(path).takeIf { it.exists() }
            ?: rootProject.file(path)
    }
}
val releaseStorePassword = signingProp("storePassword", "OPENWISP_STORE_PASSWORD")
val releaseKeyAlias = signingProp("keyAlias", "OPENWISP_KEY_ALIAS", "OPENWISP_STORE_KEY_ALIAS")
val releaseKeyPassword = signingProp("keyPassword", "OPENWISP_KEY_PASSWORD", "OPENWISP_STORE_KEY_PASSWORD")

val anyReleaseSigningConfigured = keystorePropsFile.exists() ||
    releaseStorePath != null ||
    releaseStorePassword != null ||
    releaseKeyAlias != null ||
    releaseKeyPassword != null

if (anyReleaseSigningConfigured) {
    val missingFields = buildList {
        if (releaseStorePath == null) add("storeFile / OPENWISP_STORE_FILE")
        if (releaseStorePassword == null) add("storePassword / OPENWISP_STORE_PASSWORD")
        if (releaseKeyAlias == null) add("keyAlias / OPENWISP_KEY_ALIAS")
        if (releaseKeyPassword == null) add("keyPassword / OPENWISP_KEY_PASSWORD")
    }
    if (missingFields.isNotEmpty()) {
        throw GradleException(
            "Incomplete release signing configuration. Missing: ${missingFields.joinToString(", ")}. " +
                "Provide all signing fields or remove keystore.properties / OPENWISP_* env vars for debug fallback."
        )
    }
    if (releaseStoreFile == null || !releaseStoreFile.exists()) {
        throw GradleException(
            "Configured release keystore file does not exist: ${releaseStoreFile?.path ?: releaseStorePath}"
        )
    }
}

val hasReleaseSigning = anyReleaseSigningConfigured

android {
    namespace = "com.wispflow.app"
    compileSdk = 35
    ndkVersion = "27.1.12297006"

    defaultConfig {
        applicationId = "dev.openwisp.app"
        minSdk = 28
        targetSdk = 35
        versionCode = 8
        versionName = "3.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            pickFirsts += "**/libc++_shared.so"
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

val verifyBundledDeps by tasks.registering {
    group = "verification"
    description = "Verifies that sherpa-onnx AAR and bundled ONNX audio shield assets exist."
    val requiredDeps = listOf(
        layout.projectDirectory.file("libs/sherpa-onnx-2.0.3.aar").asFile,
        layout.projectDirectory.file("src/main/assets/models/gtcrn_simple.onnx").asFile,
        layout.projectDirectory.file("src/main/assets/models/ten-vad.int8.onnx").asFile
    )
    doLast {
        val missing = requiredDeps.filter { !it.exists() || it.length() == 0L }
        if (missing.isNotEmpty()) {
            val details = missing.joinToString("\n  - ") { it.path }
            throw GradleException(
                "Missing required bundled dependencies:\n  - $details\nRun ./scripts/setup-deps.sh before building."
            )
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(verifyBundledDeps)
}

dependencies {
    implementation(project(":engine-whisper"))
    implementation(project(":engine-llama"))
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    implementation("org.apache.commons:commons-compress:1.27.1")

    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
