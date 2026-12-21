import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

val signingProps = Properties().apply {
    val explicitPath = localProps.getProperty("regents.signingPropertiesFile")
        ?: System.getenv("REGENTS_SIGNING_PROPERTIES_FILE")
        ?: "${System.getProperty("user.home")}/.regents-android-signing/keystore.properties"
    val file = file(explicitPath)
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun signingValue(propName: String, envName: String): String? =
    (System.getenv(envName) ?: signingProps.getProperty(propName))?.trim()?.takeIf { it.isNotEmpty() }

fun publicConfig(propName: String, envName: String, default: String): String {
    val raw = localProps.getProperty(propName)
        ?: System.getenv(envName)
        ?: default
    return raw.trim().replace("\\", "\\\\").replace("\"", "\\\"")
}

val releaseStorePath = signingValue("storeFile", "REGENTS_UPLOAD_STORE_FILE")
val releaseStorePassword = signingValue("storePassword", "REGENTS_UPLOAD_STORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "REGENTS_UPLOAD_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "REGENTS_UPLOAD_KEY_PASSWORD")
val hasReleaseSigning = releaseStorePath != null &&
    file(releaseStorePath).isFile &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "com.regentslabs.mobile"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    val privyAppId = publicConfig("regents.privyAppId", "REGENTS_PRIVY_APP_ID", "")
    val privyClientId = publicConfig("regents.privyClientId", "REGENTS_PRIVY_CLIENT_ID", "")

    defaultConfig {
        applicationId = "com.regentslabs.mobile"
        // T7: API 30 (Android 11+) guarantees BIOMETRIC_STRONG | DEVICE_CREDENTIAL support across all devices.
        minSdk = 30
        targetSdk = 36
        versionCode = 11
        versionName = "3.0.0-beta.11"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField(
            "String",
            "REGENTS_API_BASE_URL",
            "\"${publicConfig("regents.apiBaseUrl", "REGENTS_API_BASE_URL", "https://regents-mobile-server.fly.dev")}\""
        )
        buildConfigField(
            "String",
            "REGENTS_PRIVY_APP_ID",
            "\"$privyAppId\""
        )
        buildConfigField(
            "String",
            "REGENTS_PRIVY_CLIENT_ID",
            "\"$privyClientId\""
        )
        buildConfigField(
            "String",
            "REGENTS_CDP_PROJECT_ID",
            "\"${publicConfig("regents.cdpProjectId", "REGENTS_CDP_PROJECT_ID", "")}\""
        )
        buildConfigField(
            "String",
            "REGENTS_WRITING_ORDER_HOST",
            "\"${publicConfig("regents.writingOrderHost", "REGENTS_WRITING_ORDER_HOST", "regents.sh")}\""
        )
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                // Restrict release AAB/APK to 64-bit arm64-v8a: avoids 32-bit LiteRT-LM UnsatisfiedLinkError
                // and cuts ~39 MB of uncompressed native libraries.
                abiFilters += "arm64-v8a"
            }
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "org/bouncycastle/pqc/**"
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = false
        fatal += setOf(
            "TrustAllX509TrustManager",
            "AllowBackup",
            "ExportedService",
            "UnsafeCryptoAlgorithm",
            "HardcodedDebugMode",
            "SetWorldReadable",
            "SetWorldWritable",
        )
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

// S6: Fail release builds fast if Privy credentials or Play upload signing config are missing.
tasks.configureEach {
    if (name.contains("Release") && !name.contains("Test")) {
        doFirst {
            val resolvedPrivyAppId = publicConfig("regents.privyAppId", "REGENTS_PRIVY_APP_ID", "")
            val resolvedPrivyClientId = publicConfig("regents.privyClientId", "REGENTS_PRIVY_CLIENT_ID", "")
            if (resolvedPrivyAppId.isBlank() || resolvedPrivyClientId.isBlank()) {
                throw org.gradle.api.GradleException(
                    "Release builds require non-empty REGENTS_PRIVY_APP_ID and REGENTS_PRIVY_CLIENT_ID."
                )
            }
            val allowUnsigned = providers.gradleProperty("regents.allowUnsignedRelease").orNull == "true"
            if (!hasReleaseSigning && !allowUnsigned && (name.startsWith("bundleRelease") || name.startsWith("assembleRelease"))) {
                throw org.gradle.api.GradleException(
                    "Release builds require Play upload signing credentials (keystore.properties or REGENTS_UPLOAD_* env vars). Pass -Pregents.allowUnsignedRelease=true only for local unsigned checks."
                )
            }
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.google.tink.android)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    implementation(libs.zxing.core)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.privy.core)
    implementation(libs.litertlm.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
