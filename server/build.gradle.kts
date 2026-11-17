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
// Skip this module for that generic invocation so the root command starts only
// ZooKeeper. The explicit `:server:run` task still works normally.
val genericRootRun =
    gradle.startParameter.currentDir == rootProject.projectDir &&
        gradle.startParameter.taskNames.map { it.removePrefix(":") } == listOf("run")

tasks.named<JavaExec>("run") {
    onlyIf { !genericRootRun }
}
