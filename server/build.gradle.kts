/*
 * ChatServer application.
 */
plugins {
    application
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":api"))

    // Mailbox uses SQLite through JDBC.
    runtimeOnly("org.xerial:sqlite-jdbc:3.49.1.0")
    runtimeOnly("org.slf4j:slf4j-nop:1.7.36")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

application {
    mainClass = "dev.distributedsystems.bulletinboard.server.App"
}

// `./gradlew run` from the project root matches every module's `run` task.
// Skip this long-running module for that generic invocation; use the explicit
// `:server:run` task instead.
val genericRootRun =
    gradle.startParameter.currentDir == rootProject.projectDir &&
        gradle.startParameter.taskNames.map { it.removePrefix(":") } == listOf("run")

tasks.named<JavaExec>("run") {
    onlyIf { !genericRootRun }
}

// Tiny manual smoke test: puts one value and reads it back through a server.
// ./gradlew :server:runPutGetDemo -PdemoValue="hello"
tasks.register<JavaExec>("runPutGetDemo") {
    group = "application"
    description = "Puts and gets one value through a running server."
    mainClass.set("dev.distributedsystems.bulletinboard.server.PutGetDemo")
    classpath = sourceSets["main"].runtimeClasspath
    args(project.findProperty("demoValue")?.toString() ?: "hello from PutGetDemo")
}
