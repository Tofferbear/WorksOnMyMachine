plugins {
    id("dev.kikugie.stonecutter")
    id("net.minecraftforge.gradle") version "[7.0.17,8)" apply false
    id("me.modmuss50.mod-publish-plugin") version "2.2.1" apply false
}

stonecutter.active("1.21.5")

tasks.register("buildAll") {
    group = "build"
    description = "Builds NPCCraft for every configured Minecraft version."
    dependsOn(subprojects.map { "${it.path}:build" })
}

tasks.register("publishAll") {
    group = "publishing"
    description = "Publishes NPCCraft for every configured Minecraft version to both Modrinth and CurseForge."
    dependsOn(subprojects.map { "${it.path}:publishMods" })
}

tasks.register("publishAllCurseforge") {
    group = "publishing"
    description = "Publishes NPCCraft for every configured Minecraft version to CurseForge."
    dependsOn(subprojects.map { "${it.path}:publishCurseforge" })
}

tasks.register("publishAllModrinth") {
    group = "publishing"
    description = "Publishes NPCCraft for every configured Minecraft version to Modrinth."
    dependsOn(subprojects.map { "${it.path}:publishModrinth" })
}
