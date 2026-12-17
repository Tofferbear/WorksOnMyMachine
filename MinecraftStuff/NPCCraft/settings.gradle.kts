pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://maven.minecraftforge.net/")
        maven("https://maven.kikugie.dev/releases")
        maven("https://maven.kikugie.dev/snapshots")
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.8.0"
    id("dev.kikugie.stonecutter") version "0.7.11"
}

rootProject.name = "NPCCraft"

stonecutter {
    create(rootProject) {
        versions("1.21.5", "1.21.6", "1.21.7", "1.21.8", "1.21.9", "1.21.10")
        vcsVersion = "1.21.5"
    }
}
