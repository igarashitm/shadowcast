plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "io.github.igarashitm.shadowcast"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.igarashitm.shadowcast"
        // 31 = Android 12. ML Kit GenAI Speech Recognition "Basic" mode needs API 31+.
        minSdk = 31
        targetSdk = 36
        // CI numbers builds so an installed APK can be traced to its run; local builds stay at 1.
        val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = runNumber ?: 1
        versionName = "0.1.${runNumber ?: 0}"
    }

    signingConfigs {
        // A stable debug key lets each new debug APK install as an update over the previous one.
        // CI provides it from a secret (see AGENTS.md); without it Gradle uses ~/.android/debug.keystore.
        getByName("debug") {
            System.getenv("DEBUG_KEYSTORE_PATH")?.let { path ->
                storeFile = file(path)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            enableUnitTestCoverage = true
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        // Debug builds bundle the synthetic test podcast (scripts/test-podcast) for on-device benchmarks.
        getByName("debug").assets.directories += "src/test/resources/test-podcast"
    }

    lint {
        // Start strict: every lint warning fails the build. Suppress individual checks with a reason.
        warningsAsErrors = true
        abortOnError = true
        checkDependencies = false
        // Version-bump nags are handled by Renovate, not lint.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        textReport = true
        textOutput = file("build/reports/lint-results.txt")
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.session)

    implementation(libs.kotlinx.coroutines.android)

    // On-device speech recognition (Gemini Nano "Advanced" where supported, "Basic" on Android 12+)
    implementation(libs.mlkit.genai.speech.recognition)
    // On-device LLM (Gemini Nano) for word/idiom explanations
    implementation(libs.mlkit.genai.prompt)
    implementation(libs.mlkit.translate)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kxml2)
    // Real org.json for JVM unit tests (android.jar only has stubs)
    testImplementation(libs.org.json)
}

// List each test's outcome in the build output (CI logs are the only place to see them).
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
