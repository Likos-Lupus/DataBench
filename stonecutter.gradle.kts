plugins {
    id("dev.kikugie.stonecutter")
    id("databench.verification")
}

stonecutter active "26.1.2-fabric" /* [SC] DO NOT EDIT */

tasks.register("chiseledBuild") {
    group = "build"
    description = "Builds every registered Minecraft/Loader cell."
    dependsOn(stonecutter.tasks.names("build"))
}

tasks.register("chiseledClean") {
    group = "build"
    description = "Cleans every registered Minecraft/Loader cell."
    dependsOn(stonecutter.tasks.names("clean"))
}

tasks.register("build") {
    group = "build"
    description = "Builds every Loader cell and runs the verification tasks."
    dependsOn("chiseledBuild", "test", "checkArchitecture")
}

tasks.register("clean") {
    group = "build"
    description = "Cleans every Loader cell and the root build directory."
    dependsOn("chiseledClean")
    doLast {
        delete(rootProject.layout.buildDirectory)
    }
}
