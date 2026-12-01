// SPDX-License-Identifier: GPL-3.0-only

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.spotless)
}

// Formatting and Kotlin style (ktlint, configured in .editorconfig).
// Check: ./gradlew spotlessCheck   Fix: ./gradlew spotlessApply
spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**", ".claude/**")
        ktlint().setEditorConfigPath("$rootDir/.editorconfig")
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude("**/build/**", ".claude/**")
        ktlint().setEditorConfigPath("$rootDir/.editorconfig")
    }
}

// Everything CI checks, in one task: ./gradlew verify
tasks.register("verify") {
    group = "verification"
    description = "Formatting, Android Lint and unit tests."
    dependsOn("spotlessCheck", ":app:lintDebug", ":app:testDebugUnitTest")
}
