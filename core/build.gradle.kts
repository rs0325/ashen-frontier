plugins {
    id("ashenfrontier.mod")
}

dependencies {
    testImplementation("com.mojang:datafixerupper:8.0.16")
    testImplementation("com.google.code.gson:gson:2.10.1")
    compileOnly("mezz.jei:jei-1.21.1-neoforge:19.57.0.444")
    compileOnly("dev.emi:emi-neoforge:1.1.24+1.21.1:api")
    when (providers.gradleProperty("recipeViewer").orElse("none").get()) {
        "jei" -> runtimeOnly("mezz.jei:jei-1.21.1-neoforge:19.57.0.444")
        "emi" -> runtimeOnly("dev.emi:emi-neoforge:1.1.24+1.21.1")
    }
}

neoForge.runs.named("gameTestServer") {
    systemProperty("ashen_frontier.materialRestartDirectory", rootDir.resolve("build/material-restart").absolutePath)
    systemProperty("ashen_frontier.starterRestartFile", rootDir.resolve("build/starter-restart/claim.txt").absolutePath)
}
neoForge.runs.register("starterRestartCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("starter-restart-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_starter_restart")
    systemProperty("ashen_frontier.starterRestartFile", rootDir.resolve("build/starter-restart/claim.txt").absolutePath)
}
tasks.named("runStarterRestartCheck") {
    dependsOn("runGameTestServer")
}

neoForge.runs.register("materialRestartCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("material-restart-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_material_restart")
    systemProperty("ashen_frontier.materialRestartDirectory", rootDir.resolve("build/material-restart").absolutePath)
}

tasks.named("runMaterialRestartCheck") {
    dependsOn("runGameTestServer")
}
