plugins {
    id("com.diffplug.spotless") version "8.11.0"
}

repositories {
    mavenCentral()
}

spotless {
    java {
        target("**/src/**/*.java")
        targetExclude("**/build/**")

        palantirJavaFormat()

        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }

    kotlinGradle {
        target("*.gradle.kts", "**/build.gradle.kts")
        ktlint()
    }
}
