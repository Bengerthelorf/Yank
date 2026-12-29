plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Optional public HF repository, never a token or a model directory.
val modelRepo = providers.gradleProperty("yankModelRepo").orElse("").get()
val hubPart = "[A-Za-z0-9_][A-Za-z0-9._-]{0,95}"
require(modelRepo.isEmpty() || (
    modelRepo.matches(Regex("$hubPart/$hubPart(?:@(?:main|[A-Fa-f0-9]{40}))?")) &&
        modelRepo.substringBefore('@').split('/').none {
            it.endsWith('.') || it.endsWith('-') || ".." in it || "--" in it || it.endsWith(".git")
        }
    )) { "Use a public owner/repository with an optional full commit hash" }

android {
    namespace = "homes.snaix.app.yank"
    compileSdk = 37
    compileSdkMinor = 1
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "homes.snaix.app.yank"
        minSdk = 26
        ndk.abiFilters += "arm64-v8a"
        targetSdk = 36
        buildConfigField("String", "MODEL_REPO", "\"$modelRepo\"")
        versionCode = 3
        versionName = "0.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs.getByName("debug") {
        providers.environmentVariable("YANK_TEST_KEYSTORE").orNull?.let { storeFile = file(it) }
    }

    androidResources {
        localeFilters += listOf(
            "en", "en-rUS", "en-rGB", "en-rAU", "en-rCA", "en-rIN", "en-rPH",
            "zh", "zh-rCN", "zh-rTW", "zh-rHK", "b+zh+Hans", "b+zh+Hant",
        )
    }

    // Android's Java binding loads the small APK-resident JNI bridge. The engine it
    // links against is verified and preloaded by the optional offline model pack.
    packaging.jniLibs.excludes += "**/libonnxruntime.so"

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-test"
        }
        create("preview") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-test"
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures { buildConfig = true }
    sourceSets.getByName("preview").res.srcDir("src/debug/res")
    sourceSets.getByName("androidTest").assets.directories.add("schemas")
    sourceSets.getByName("androidTest").assets.directories.add("src/test/resources")
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// SESL artifacts replace Jetpack classes under the same AndroidX namespaces.
configurations.configureEach {
    listOf(
        "androidx.core" to "core", "androidx.core" to "core-ktx",
        "androidx.appcompat" to "appcompat",
        "androidx.fragment" to "fragment", "androidx.fragment" to "fragment-ktx",
        "androidx.customview" to "customview",
        "androidx.coordinatorlayout" to "coordinatorlayout",
        "androidx.drawerlayout" to "drawerlayout",
        "androidx.viewpager" to "viewpager", "androidx.viewpager2" to "viewpager2",
        "androidx.preference" to "preference", "androidx.recyclerview" to "recyclerview",
        "androidx.slidingpanelayout" to "slidingpanelayout",
        "androidx.swiperefreshlayout" to "swiperefreshlayout",
        "com.google.android.material" to "material",
    ).forEach { (group, module) -> exclude(group = group, module = module) }
}

dependencies {
    implementation(libs.oneui.design) {
        // Optional picker modules share an Android namespace. This app uses the system picker.
        exclude(group = "sesl.androidx.picker", module = "picker-app")
        exclude(group = "sesl.androidx.picker", module = "picker-color")
        // CameraX and ML Kit are only used by One UI's QR scanner, which the app does not expose.
        exclude(group = "androidx.camera")
        exclude(group = "com.google.android.gms", module = "play-services-mlkit-barcode-scanning")
        exclude(group = "com.google.mlkit", module = "barcode-scanning-common")
    }
    implementation(libs.oneui.icons)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.viewmodel)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.android)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.client.logging)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.zxing.core)
    implementation(libs.mlkit.ocr)
    implementation(libs.kotlinx.coroutines.tasks)
    implementation(libs.coil)
    debugImplementation(libs.timber)
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.turbine)
    testImplementation(libs.truth)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.truth)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
