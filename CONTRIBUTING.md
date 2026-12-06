# Contributing to Shadowcast

Thanks for your interest. Shadowcast is an Android app for English (and Japanese) listening and
shadowing practice that does everything on the device. This page covers how to build it, what a good
change looks like and how changes are checked. [`AGENTS.md`](AGENTS.md) holds the detailed rules
(architecture, code style, tests, privacy), written for people and coding agents alike; please read
it before a larger change.

## Pull requests

1. **Open an issue first** for anything bigger than a small fix (a typo, an obvious bug), so the
   change can be agreed before you write it.
2. **Sign the [Contributor License Agreement](CLA.md)** on your first pull request. It's required
   for every contribution. A bot comments on the pull request; sign by posting this comment there:

   > I have read the CLA Document and I hereby sign the CLA

   You sign once; your later pull requests pass the check without it.
3. **Follow the rules below:** build and tests, commits, dependencies and licences. CI runs the same
   checks on your pull request.
4. **Fill in the pull request template:** the issue it addresses, what changed and why, the tests,
   and what you checked on a device. Device checks go in the pull request description.

## Build and test

You need JDK 21 and the Android SDK (`compileSdk` 36). Building works with JDK 17 or newer, but the
unit tests need JDK 21: Robolectric's Android 16 (SDK 36) sandbox runs only on it. CI uses Temurin 21.
The app itself still targets Java 17. Then:

```bash
./gradlew spotlessApply        # format (ktlint)
./gradlew verify               # what CI checks: formatting, Android Lint, unit tests
./gradlew :app:assembleDebug   # debug APK in app/build/outputs/apk/debug/
```

- **Unit tests** run on the JVM and need no device. Logic lives in plain Kotlin packages (audio,
  transcript, feed, dictionary, …) so it can be tested there. Patch coverage of those packages is
  expected to be 80% or more (Codecov checks pull requests).
- **On-device behaviour** (ML Kit, MediaCodec, Gemini Nano, permissions) can't be tested in CI. Say
  what you checked on a device in the pull request. The in-app *Debug* screen's log is how device
  problems get reported.
- **Lint** runs with warnings as errors. Fix the cause; suppress a check only with a comment saying
  why.

## Commits

- [Conventional Commits](https://www.conventionalcommits.org): `<type>(<scope>): <description>`,
  where types are `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`,
  `chore` and `revert`. Scopes and the full rules are in `AGENTS.md`.
- The subject is in the imperative mood, starts lower-case, has no trailing period and is at most
  72 characters. The body explains *why*, wrapped at 72 columns. One logical change per commit.
- Enable the commit-message hook once per clone: `git config core.hooksPath .githooks`. CI runs the
  same check.

## Dependencies and licences

- Add dependencies only through `gradle/libs.versions.toml`.
- Every dependency and every downloaded model or dataset needs a licence entry in
  `scripts/third-party/licences.json`. Run `python3 scripts/third-party/generate.py` and commit the
  updated [`THIRD_PARTY.md`](THIRD_PARTY.md); CI fails when it is out of date.
- Models and dictionaries are downloaded on first use, never bundled, and pinned with a SHA-256.
  Weights or data under non-commercial or research-only terms aren't accepted.
- No network calls, cloud APIs, analytics or crash reporting without a decision recorded in the
  README.

## Interface text

User-visible text goes into string resources (`app/src/main/res/values/strings_*.xml`) with a
Japanese counterpart in `values-ja/`; lint fails on a missing translation. Debug-only screens stay
in English.

## Device checks

Changes that need a device get a checklist item in issue
[#74](https://github.com/igarashitm/shadowcast/issues/74), which the maintainer works through on real
hardware. In a pull request, say in its description what you checked on a device.

## Code of conduct

There is no separate code of conduct yet. Be respectful and constructive in issues and reviews.
