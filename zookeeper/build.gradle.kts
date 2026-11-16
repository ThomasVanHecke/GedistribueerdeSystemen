/*
 * ZooKeeper-like server registry.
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
    mainClass = "dev.distributedsystems.bulletinboard.zookeeper.App"
}
