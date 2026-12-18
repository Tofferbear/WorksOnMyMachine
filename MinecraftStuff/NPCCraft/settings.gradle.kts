pluginManagement {
    repositories {
        maven("https://maven.minecraftforge.net/")
        gradlePluginPortal()
        mavenCentral()
        maven("https://maven.kikugie.dev/releases")
        maven("https://maven.kikugie.dev/snapshots")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("dev.kikugie.stonecutter") version "0.10.1"
}

rootProject.name = "NPCCraft"

stonecutter {
    create(rootProject) {
        versions(
            "1.21.5", "1.21.6", "1.21.7", "1.21.8", "1.21.9", "1.21.10", "1.21.11",
            "26.1.2", "26.2", "26.3", "26.4"
        )
        vcsVersion = "1.21.5"
    }
}
