plugins {
    id("dev.kikugie.stonecutter")
    id("net.minecraftforge.gradle") version "[7.0.17,8)" apply false
}

stonecutter.active("1.21.5")

tasks.register("buildAll") {
    group = "build"
    description = "Builds NPCCraft for every configured Minecraft version."
    dependsOn(subprojects.map { "${it.path}:build" })
}
