/*
 * Reserved module for the Java crypto (JCA/JCE) implementation.
 * No implementation yet - this only reserves the module/package structure.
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
