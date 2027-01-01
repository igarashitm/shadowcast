import com.android.build.api.variant.FilterConfiguration
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.inject.Inject
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

/**
 * The ABIs the native libraries (sherpa-onnx, ML Kit) are shipped for: phones and Intel
 * Chromebooks/emulators, in versionCode order. `abiFilters` and the split list them again as
 * literals, which Android Lint's ChromeOS ABI check needs to see.
 */
val abis = listOf("arm64-v8a", "x86_64")

// CI numbers builds so an installed APK can be traced to its run; local builds stay at 1.
val runNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
val baseVersionCode = runNumber ?: 1

/** True when a release APK is being built, which splits by ABI (see `splits` below). */
val splitByAbi = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }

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
        versionCode = baseVersionCode
        versionName = "0.1.${runNumber ?: 0}"
        if (!splitByAbi) {
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
    }

    // Release APKs come one per ABI (plus a universal one), since the native libraries are most of
    // the size. Debug builds, including CI's latest-debug, stay a single universal APK: AGP would
    // apply the split to every variant, so it is only turned on when a release is being built.
    // Per-app language (#64): Android 13+ offers English and Japanese under Settings › Apps ›
    // Shadowcast › Language. AGP writes the locale config from the values-* folders, with
    // res/resources.properties naming the default folder's language.
    androidResources {
        generateLocaleConfig = true
    }

    splits {
        abi {
            isEnable = splitByAbi
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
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

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        // Compress native libraries in the APK (about 160 MB uncompressed with ONNX Runtime and ML Kit
        // Translation for two ABIs); Android extracts them at install time.
        jniLibs.useLegacyPackaging = true
        // Kuromoji's two jars (#61) carry the same licence, notice and contributors files; keep one of each.
        resources.pickFirsts += listOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/CONTRIBUTORS.md")
        // Splitting by ABI turns abiFilters off, so leave out the ABIs some libraries also ship.
        if (splitByAbi) jniLibs.excludes += listOf("lib/armeabi-v7a/**", "lib/x86/**")
        // sherpa-onnx and onnxruntime-android (the translation benchmark, #88) both ship ONNX Runtime's
        // libonnxruntime.so. checkOnnxRuntimeMatch makes sure they're the same version, so either copy
        // serves both, and the APK keeps one.
        jniLibs.pickFirsts += "lib/*/libonnxruntime.so"
    }

    sourceSets {
        // Debug builds bundle the synthetic test podcast (scripts/test-podcast) for on-device benchmarks.
        getByName("debug").assets.directories += "src/test/resources/test-podcast"
        // And the LLM lookup benchmark's fixed lookups (#43).
        getByName("debug").assets.directories += "src/test/resources/llm-benchmark"
    }

    lint {
        // Start strict: every lint warning fails the build. Suppress individual checks with a reason.
        warningsAsErrors = true
        abortOnError = true
        checkDependencies = false
        // Version-bump nags are handled by Renovate, not lint.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        // Every interface string needs its Japanese (#64), and a Japanese string its English: a
        // feature can't ship with text only one of them has.
        error += setOf("MissingTranslation", "ExtraTranslation")
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

// Each ABI's release APK gets its own versionCode (base × 10 + ABI index, universal 0), so an
// update installs over the APK of the same ABI and a device never gets offered a downgrade.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        for (output in variant.outputs) {
            val abi = output.filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            val index = abi?.let { abis.indexOf(it) + 1 } ?: 0
            output.versionCode.set(baseVersionCode * 10 + index)
        }
    }
}

/**
 * Downloads a release file once into Gradle's cache (which CI keeps between runs) and checks its
 * SHA-256, for dependencies that aren't published to a Maven repository.
 */
abstract class FetchVerifiedFile : DefaultTask() {
    @get:Input abstract val url: Property<String>

    @get:Input abstract val sha256: Property<String>

    @get:OutputFile abstract val output: RegularFileProperty

    @TaskAction
    fun fetch() {
        val target = output.get().asFile
        if (target.exists() && digest(target) == sha256.get()) {
            logger.lifecycle("${target.name}: using the verified copy in ${target.parent}")
            return
        }
        logger.lifecycle("${target.name}: downloading ${url.get()}")
        target.parentFile.mkdirs()
        val part = File(target.path + ".part")
        URI(url.get()).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
        val actual = digest(part)
        if (actual != sha256.get()) {
            part.delete()
            throw GradleException(
                "${url.get()} has SHA-256 $actual, expected ${sha256.get()}. After a version update, set the " +
                    "new release's SHA-256 in app/build.gradle.kts (see AGENTS.md); otherwise the download is corrupt.",
            )
        }
        part.renameTo(target)
    }

    private fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * sherpa-onnx (speaker embeddings, #36) is only published as an AAR on its GitHub releases. Renovate
 * proposes new versions in the catalog (a custom regex manager in renovate.json); this hash has to
 * be updated by hand in the same PR, so until it is, the PR fails here and waits for review.
 */
val fetchSherpaOnnx = tasks.register<FetchVerifiedFile>("fetchSherpaOnnx") {
    val version = libs.versions.sherpaOnnx.get()
    url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$version/sherpa-onnx-$version.aar"
    sha256 = "03f9c4df965f21c71269365a7951a7f23b5696fddd093fa318c80d65550ab780"
    output = File(gradle.gradleUserHomeDir, "caches/shadowcast/sherpa-onnx-$version.aar")
}

/**
 * Fails the build when the ONNX Runtime bundled in sherpa-onnx's AAR isn't the catalog's
 * onnxruntime-android version. The APK keeps one libonnxruntime.so for both, and each binds to
 * versioned symbols (`OrtGetApiBase@VERS_1.27.0`), so a mismatch would only show on a device, as a
 * library that fails to load.
 */
abstract class CheckOnnxRuntimeMatch : DefaultTask() {
    @get:InputFile abstract val sherpaAar: RegularFileProperty

    @get:Input abstract val onnxRuntimeVersion: Property<String>

    @TaskAction
    fun check() {
        val version = onnxRuntimeVersion.get()
        val symbol = "VERS_$version\u0000".toByteArray()
        val bundled = ZipFile(sherpaAar.get().asFile).use { zip ->
            val entry = zip.getEntry("jni/arm64-v8a/libonnxruntime.so")
                ?: throw GradleException("sherpa-onnx's AAR has no jni/arm64-v8a/libonnxruntime.so")
            zip.getInputStream(entry).use { it.readBytes() }
        }
        if (!contains(bundled, symbol)) {
            throw GradleException(
                "sherpa-onnx bundles a different ONNX Runtime than onnxruntime-android $version. Set onnxruntime " +
                    "in gradle/libs.versions.toml to the version sherpa-onnx's release was built with " +
                    "(onnxruntime_version in its build-android-arm64-v8a.sh); see AGENTS.md.",
            )
        }
    }

    private fun contains(bytes: ByteArray, part: ByteArray): Boolean {
        outer@ for (i in 0..bytes.size - part.size) {
            for (j in part.indices) if (bytes[i + j] != part[j]) continue@outer
            return true
        }
        return false
    }
}

val checkOnnxRuntimeMatch = tasks.register<CheckOnnxRuntimeMatch>("checkOnnxRuntimeMatch") {
    sherpaAar = fetchSherpaOnnx.flatMap { it.output }
    onnxRuntimeVersion = libs.versions.onnxruntime
}

tasks.named("preBuild") { dependsOn(checkOnnxRuntimeMatch) }

/** llama.cpp's source, for [BuildLlamaCpp]. After changing `llamaCpp` in the catalog, set the new archive's hash. */
val fetchLlamaCpp = tasks.register<FetchVerifiedFile>("fetchLlamaCpp") {
    val version = libs.versions.llamaCpp.get()
    url = "https://github.com/ggml-org/llama.cpp/archive/refs/tags/v$version.tar.gz"
    sha256 = "dd8df5a3c2ce85d42f6a5fbaedfaac9211916fa39c1ed5b2ddf34bbc6b1f097c"
    output = File(gradle.gradleUserHomeDir, "caches/shadowcast/llama.cpp-$version.tar.gz")
}

/** Compiles app/src/main/cpp with llama.cpp into one stripped library per ABI. Cacheable: it takes a minute or more. */
@CacheableTask
abstract class BuildLlamaCpp @Inject constructor(
    private val exec: ExecOperations,
    private val files: FileSystemOperations,
    private val archives: ArchiveOperations,
) : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val source: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val wrapper: DirectoryProperty

    @get:Input abstract val abis: ListProperty<String>

    @get:Input abstract val ndkVersion: Property<String>

    @get:Input abstract val cmakeVersion: Property<String>

    @get:Internal abstract val sdk: DirectoryProperty

    /** The command that installs what is missing, for the error message. */
    @get:Internal abstract val installHint: Property<String>

    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        val cmake = sdk.dir("cmake/${cmakeVersion.get()}/bin").get().asFile
        val ndk = sdk.dir("ndk/${ndkVersion.get()}").get().asFile
        if (!cmake.isDirectory || !ndk.isDirectory) {
            throw GradleException(
                "llama.cpp needs the NDK ${ndkVersion.get()} and CMake ${cmakeVersion.get()} in the Android SDK. " +
                    "Install them, then build again: ${installHint.get()}",
            )
        }
        files.sync {
            from(archives.tarTree(source))
            into(File(temporaryDir, "source"))
        }
        val unpacked = File(temporaryDir, "source").listFiles().orEmpty().single()
        output.get().asFile.deleteRecursively()
        for (abi in abis.get()) {
            val dir = File(temporaryDir, abi)
            exec.exec {
                commandLine(
                    File(cmake, "cmake"), "-S", wrapper.get().asFile, "-B", dir, "-G", "Ninja",
                    "-DCMAKE_MAKE_PROGRAM=${File(cmake, "ninja")}",
                    "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake",
                    "-DANDROID_ABI=$abi", "-DANDROID_PLATFORM=android-31", "-DANDROID_STL=c++_static",
                    "-DCMAKE_BUILD_TYPE=Release", "-DLLAMA_SOURCE=$unpacked",
                )
            }
            exec.exec { commandLine(File(cmake, "cmake"), "--build", dir, "--target", "llama_jni") }
            files.copy {
                from(File(dir, "libllama_jni.so"))
                into(output.dir(abi))
            }
        }
    }
}

// llama.cpp, for LFM in Japanese lookups (#93) and a debug benchmark: only for arm64, since a computer's emulator is
// far too slow without the dot-product instructions (`-PllamaAbis=x86_64` builds it for one). A debug build
// works without the NDK, which most changes don't need; the app then doesn't offer the model. A release
// build has the library or fails.
androidComponents {
    onVariants { variant ->
        val ndk = "29.0.14206865"
        val cmake = "3.31.6"
        val sdkDir = sdkComponents.sdkDirectory
        val missing = listOf("ndk/$ndk", "cmake/$cmake").filterNot { sdkDir.get().dir(it).asFile.isDirectory }
        val install = "sdkmanager \"ndk;$ndk\" \"cmake;$cmake\""
        if (missing.isNotEmpty() && variant.buildType == "debug") {
            logger.lifecycle(
                "Building without llama.cpp (Japanese explanations in lookups): the Android SDK has no " +
                    "${missing.joinToString()}. To include it: $install",
            )
            return@onVariants
        }
        val name = "buildLlamaCpp" + variant.name.replaceFirstChar { it.uppercase() }
        val build = tasks.register<BuildLlamaCpp>(name) {
            source = fetchLlamaCpp.flatMap { it.output }
            wrapper = layout.projectDirectory.dir("src/main/cpp")
            abis = providers.gradleProperty("llamaAbis").orElse("arm64-v8a").map { it.split(",") }
            ndkVersion = ndk
            cmakeVersion = cmake
            sdk = sdkDir
            installHint = install
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(build, BuildLlamaCpp::output)
    }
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
    // On-device LLM for lookups without Gemini Nano, and the debug benchmark (#43).
    implementation(libs.litertlm.android)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.extractor)
    implementation(libs.androidx.media3.session)

    implementation(libs.kotlinx.coroutines.android)

    // On-device speech recognition (Gemini Nano "Advanced" where supported, "Basic" on Android 12+)
    implementation(libs.mlkit.genai.speech.recognition)
    // On-device LLM (Gemini Nano) for word/idiom explanations
    implementation(libs.mlkit.genai.prompt)
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Japanese word segmentation (#61): Kuromoji with its IPADIC dictionary, pure Java.
    implementation(libs.kuromoji.ipadic)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(files(fetchSherpaOnnx.flatMap { it.output }))
    implementation(libs.onnxruntime.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kxml2)
    // Real org.json for JVM unit tests (android.jar only has stubs)
    testImplementation(libs.org.json)
    // Reads the dictionary fixture packs (#50) with the same SQL as Android's SQLite.
    testImplementation(libs.sqlite.jdbc)
    // Robolectric: Android and Compose on the JVM, for glue and UI tests (Room in memory, composables).
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.room.testing)
    testImplementation(composeBom)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// List each test's outcome in the build output (CI logs are the only place to see them).
tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Robolectric loads app classes in its own sandbox; JaCoCo counts them only with this. AGP applies
// the jacoco plugin late, so this waits for it.
pluginManager.withPlugin("jacoco") {
    tasks.withType<Test>().configureEach {
        extensions.configure<JacocoTaskExtension> {
            isIncludeNoLocationClasses = true
            excludes = listOf("jdk.internal.*")
        }
    }
}
