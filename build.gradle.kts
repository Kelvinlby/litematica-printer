plugins {
    id("base")
    id("net.fabricmc.fabric-loom").version("1.20.2").apply(false)
}

subprojects {
    apply<JavaPlugin>()
    apply(plugin = "net.fabricmc.fabric-loom")
    repositories {
        mavenCentral()
    }
}

// This branch builds only the native Minecraft 26.3 module.
tasks.named("build") {
    dependsOn(":v26_3:build")
}

tasks.named("check") {
    dependsOn(":v26_3:check")
}

tasks.named("clean") {
    dependsOn(":v26_3:clean")
}
