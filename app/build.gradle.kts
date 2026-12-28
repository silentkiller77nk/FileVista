plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val releaseKeystorePath = System.getenv("FILEVISTA_KEYSTORE_PATH")
    ?: providers.gradleProperty("FILEVISTA_KEYSTORE_PATH").orNull
val releaseKeystorePass = System.getenv("FILEVISTA_KEYSTORE_PASS")
    ?: providers.gradleProperty("FILEVISTA_KEYSTORE_PASS").orNull
val releaseKeyAlias = System.getenv("FILEVISTA_KEY_ALIAS")
    ?: providers.gradleProperty("FILEVISTA_KEY_ALIAS").orNull
val releaseKeyPass = System.getenv("FILEVISTA_KEY_PASS")
    ?: providers.gradleProperty("FILEVISTA_KEY_PASS").orNull
val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank() &&
    !releaseKeystorePass.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPass.isNullOrBlank()

val entitlementApiBaseUrl = (
    providers.gradleProperty("FILEVISTA_ENTITLEMENT_API_URL").orNull
        ?: providers.environmentVariable("FILEVISTA_ENTITLEMENT_API_URL").orNull
        ?: ""
    )
    .trim()
    .trimEnd('/')
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.filevista.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.filevista.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "ENTITLEMENT_API_BASE_URL", "\"$entitlementApiBaseUrl\"")
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePass
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "DebugProbesKt.bin"
        }
    }
}

tasks.matching {
    it.name == "assembleRelease" || it.name == "packageRelease" || it.name == "bundleRelease"
}.configureEach {
    doFirst {
        val keystorePath = releaseKeystorePath
        if (!hasReleaseSigning || keystorePath == null || !project.file(keystorePath).isFile) {
            throw GradleException(
                "Release signing credentials (FILEVISTA_KEYSTORE_PATH/PASS, FILEVISTA_KEY_ALIAS/PASS) " +
                    "must be configured to build a release artifact."
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidsvg)
    implementation(libs.androidx.exifinterface)
    implementation(platform(libs.sora.editor.bom))
    implementation(libs.sora.editor)
    implementation(libs.billing.ktx)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
