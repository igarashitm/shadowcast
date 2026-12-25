# AGENTS.md

Guidance for AI coding agents (and humans) working in this repository.

## Project

Shadowcast is an Android app for English listening and shadowing practice with podcast audio.
It transcribes episodes **on-device** (ML Kit GenAI Speech Recognition), highlights the word being
spoken, lets the user tap a word to jump there, and explains selected words/idioms with Gemini Nano
(ML Kit Prompt API). See `README.md` for features and how transcription works.

- Language: Kotlin, Jetpack Compose (Material 3), Media3 ExoPlayer, coroutines/Flow
- `minSdk` 31 (Basic speech recognition needs Android 12+), `targetSdk`/`compileSdk` 36
- Single module `:app`, package `io.github.igarashitm.shadowcast`
- Dependencies and versions live only in `gradle/libs.versions.toml`. Exception: sherpa-onnx (speaker
  labels) has no Maven artifact; `app/build.gradle.kts` fetches its release AAR with a pinned SHA-256
  (`fetchSherpaOnnx`). Renovate opens a reviewed PR for new releases (custom regex manager), which
  fails CI until the hash matches: download `sherpa-onnx-<version>.aar` from the release, run
  `sha256sum` on it, and commit that hash on the PR branch. onnxruntime-android (the translation
  benchmark, #88) shares sherpa-onnx's `libonnxruntime.so`, so the two move in lockstep: in the same PR,
  set `onnxruntime` to the ONNX Runtime the release bundles (`onnxruntime_version` in its
  `build-android-arm64-v8a.sh`), which must be published on Maven Central; otherwise stay on the
  current pair. `checkOnnxRuntimeMatch` fails the build while they differ, and Renovate never
  updates onnxruntime-android on its own

## Commands

```bash
./gradlew spotlessApply        # format (ktlint); run before committing
./gradlew verify               # everything CI checks: formatting, Android Lint, unit tests
./gradlew :app:assembleDebug   # debug APK -> app/build/outputs/apk/debug/
./gradlew :app:assembleRelease # unsigned release APKs, one per ABI plus universal -> app/build/outputs/apk/release/
./gradlew :app:createDebugUnitTestCoverageReport  # unit tests + JaCoCo -> app/build/reports/coverage/test/debug/
```

CI (`.github/workflows/build.yml`) runs commit message checks, `spotlessCheck`, `lintDebug`,
unit tests with coverage and the debug build. On a formatting failure it uploads `spotless.patch`.
Coverage is uploaded to Codecov (OIDC, no token secret; settings in `codecov.yml`).
Enable the local commit-msg hook once per clone: `git config core.hooksPath .githooks`.

Once the e2e flows pass on `main`, CI replaces the APK on the `latest-debug` pre-release, only for the
newest commit (`shadowcast-debug.apk`, a fixed link); APKs aren't kept as Actions artifacts, which would fill the
private repository's storage quota.

CI signs debug APKs with a fixed debug key from the `DEBUG_KEYSTORE_BASE64` secret (a standard
debug keystore: store and key password `android`, alias `androiddebugkey`), so each build installs
as an update. Use the same file as `~/.android/debug.keystore` to make local builds match. It's a
debug key, not a release key, but it still stays out of the repository.

## Rules

### Commits
- [Conventional Commits](https://www.conventionalcommits.org): `<type>(<scope>): <description>`
  - Types: `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
  - Scopes (optional): `transcription`, `audio`, `player`, `library`, `lookup`, `ui`, `debug`, `deps`
  - Subject: imperative mood, lower-case start, no trailing period, at most 72 characters
- Body explains *why*, wrapped at 72 columns. One logical change per commit.
- While prototyping, committing directly to `main` is fine. CI must stay green.
- Dependency updates come from Renovate (`renovate.json`): minor/patch updates automerge after CI
  passes; Kotlin, ML Kit and the Android build toolchain (AGP, Compose, Gradle wrapper, grouped
  because a Compose BOM can require a newer AGP and compileSdk) always wait for review. Bot
  commits are exempt from the commit message check.

### Code style
- Follow the [Android Kotlin style guide](https://developer.android.com/kotlin/style-guide) and the
  [Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html). ktlint enforces
  them (config in `.editorconfig`, 120 columns). Don't hand-format; run `spotlessApply`.
- Android Lint runs with warnings as errors. Fix the cause; suppress a check only with a comment
  explaining why.
- No `!!` unless the invariant is obvious from the line above. Prefer immutable data classes and `val`.
- KDoc on public classes and on any non-obvious decision (especially workarounds for ML Kit behavior).

### Architecture
- UI is stateless Compose: screens take state and callbacks. View models own state and background
  jobs: `ShadowcastViewModel` the player screen, transcription and lookup; `PodcastsViewModel` the
  subscriptions. Playback runs in `playback/PlaybackService` (Media3 session), which the player
  screen controls through a `MediaController`; the service also saves positions. Shared singletons
  (database, repositories) come from `AppContainer`. No business logic in composables.
- Keep algorithms (audio segmentation, timing estimation, codecs, prompts) in plain Kotlin with no
  Android dependencies, so they are covered by JVM unit tests in `app/src/test`.
- Decisions belong in plain Kotlin too, not in view models, services or composables: view models
  only wire state and run jobs. For a new feature, write its rules as plain Kotlin from the start;
  for existing code, move them out when touching it (e.g. `feed/DirectorySearch`,
  `transcript/OwnPlayerActions`).
- Coroutines: use `viewModelScope` or structured scopes, never `GlobalScope`. Blocking I/O goes on
  `Dispatchers.IO`. Rethrow `CancellationException`.
- Log through `debug/DebugLog` (not `android.util.Log`) so diagnostics show up in the in-app debug
  screen, which is how device problems get reported.
- Errors shown to the user must say what happened and what to do next.

### Privacy and platform
- Everything runs on-device. Do not add network calls, cloud APIs, analytics or crash reporting
  without an explicit decision recorded in the README.
- `RECORD_AUDIO` is requested only because Android's speech recognizer requires it, even for files.
  Never record from the microphone without a feature that clearly asks for it.
- ML Kit GenAI APIs are alpha/beta and change often. Check the official docs for exact API shapes;
  their artifacts set the minimum Kotlin version (currently 2.4).

### Tests
- Add or update unit tests for any change to pure logic. Tests must not need a device. Tests guard
  behaviour that could plausibly break; no tests just for coverage.
- Glue and UI are tested on the JVM with Robolectric (`@RunWith(AndroidJUnit4::class)`), also in
  `app/src/test`, next to the code's package: Room DAOs and stores on an in-memory database
  (`Room.inMemoryDatabaseBuilder`), and composables with Compose UI tests (`createComposeRule()`).
  `robolectric.properties` gives them a plain `Application`, so the app's startup (WorkManager,
  `AppContainer`) doesn't run; pass what the code needs. Use Robolectric only where plain Kotlin
  can't reach: each test class starts an Android sandbox (seconds).
- Keep patch coverage of the logic packages (`audio`, `transcript`, `data`, `feed`, `download`, `net`, `speaker`,
  `lookup`, `ai`, `benchmark`, `asr`, `language`, `dictionary`, `sync`) at 80% or more; Codecov checks it on PRs. UI coverage is informational.
  Android/ML Kit glue inside those packages is listed as the `platform` component in
  `codecov.yml` (informational too); add new glue files there, and keep glue thin.
- `app/src/test/resources/test-podcast/` holds a synthetic podcast with known sentence timings,
  generated by `scripts/test-podcast/generate.py` (see its README). Fixture tests skip when it's
  absent. Regenerate it after changing `script.json` and commit the WAV and `ground-truth.json`
  together. Debug builds bundle it for the on-device *Timing report* (Debug screen).
- Device behavior (ML Kit, MediaCodec, permissions) can't be tested in CI. Say so in the commit or
  PR, and describe what to check on a device (the debug log helps).

### Don't
- Commit secrets, keystores (`*.jks`, `*.keystore`), `local.properties` or generated files
  (deliberate exceptions: the test podcast fixture, and Room's schema files in `app/schemas/`, which
  future migrations are checked against; piper voice models are never committed).
- Add dependencies outside the version catalog, or bump Kotlin/AGP without checking ML Kit compatibility.
