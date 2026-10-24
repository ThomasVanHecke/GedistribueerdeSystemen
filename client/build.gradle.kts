/*
 * ChatClient application.
 */
plugins {
    application
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":api"))
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

application {
    mainClass = "dev.distributedsystems.bulletinboard.client.App"
}

// Forward the console's stdin to the application so Scanner can read input.
tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}
