/*
 * Shared RMI contracts (interfaces + message types) used by both server and client.
 */
plugins {
    `java-library`
}

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}
