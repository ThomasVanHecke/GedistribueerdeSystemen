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

// `./gradlew run` from the project root matches every module's `run` task.
// Skip this module for that generic invocation so the root command starts only
// ZooKeeper. The explicit `:client:run` task still works normally.
val genericRootRun =
    gradle.startParameter.currentDir == rootProject.projectDir &&
        gradle.startParameter.taskNames.map { it.removePrefix(":") } == listOf("run")

// Forward the console's stdin to the application so Scanner can read input.
tasks.named<JavaExec>("run") {
    standardInput = System.`in`
    enabled = !genericRootRun
}
