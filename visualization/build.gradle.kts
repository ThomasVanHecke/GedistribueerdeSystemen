/*
 * Live visualization monitor: UDP event listener + HTTP UI server.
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
    mainClass = "dev.distributedsystems.bulletinboard.viz.Monitor"
}

// `./gradlew run` from the project root matches every module's `run` task.
// Skip this long-running module for that generic invocation; use the explicit
// `:visualization:run` task instead.
val genericRootRun =
    gradle.startParameter.currentDir == rootProject.projectDir &&
        gradle.startParameter.taskNames.map { it.removePrefix(":") } == listOf("run")

tasks.named<JavaExec>("run") {
    onlyIf { !genericRootRun }
}
