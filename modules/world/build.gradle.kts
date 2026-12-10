plugins {
    id("ashenfrontier.mod")
}

val screenshots = sourceSets.create("screenshots") {
    java.srcDir(rootDir.resolve("tools/screenshots/src/main/java"))
    resources.srcDir(rootDir.resolve("tools/screenshots/src/main/resources"))
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
configurations[screenshots.implementationConfigurationName].extendsFrom(configurations.implementation.get())
sourceSets.test {
    java.srcDir(rootDir.resolve("tools/screenshots/src/test/java"))
    compileClasspath += screenshots.output
    runtimeClasspath += screenshots.output
}
tasks.named("check") { dependsOn(screenshots.classesTaskName) }

val planPath = providers.gradleProperty("plan").orElse("").get()
val planFile = rootDir.resolve(planPath).absoluteFile
val screenshotOutput = rootDir.resolve("build/screenshots/${planFile.nameWithoutExtension}")
val prepareScreenshotRun = tasks.register("prepareScreenshotRun") {
    val plan = planPath
    val input = planFile
    val clientDir = screenshotOutput.resolve("client")
    doLast {
        require(plan.isNotBlank() && input.isFile) { "-Pplan=<撮影計画JSON>を指定してください" }
        require(input.nameWithoutExtension.matches(Regex("[a-zA-Z0-9_-]+"))) { "計画ファイル名には英数字・_・-を使ってください" }
        clientDir.resolve("config").mkdirs()
        clientDir.resolve("config/fml.toml").writeText("earlyWindowControl = false\n")
        clientDir.resolve("options.txt").writeText("fullscreen:false\npauseOnLostFocus:false\nsoundCategory_master:0.0\nonboardAccessibility:false\n")
    }
}

neoForge {
    addModdingDependenciesTo(screenshots)
    val captureMod = mods.register("ashen_frontier_screenshots") { sourceSet(screenshots) }
    runs.configureEach {
        if (name != "screenshots") {
            loadedMods.set(provider { mods.filter { it.name != captureMod.name } })
        }
    }
    runs.register("screenshots") {
        client()
        disableIdeRun()
        sourceSet.set(screenshots)
        gameDirectory.set(screenshotOutput.resolve("client"))
        taskBefore(prepareScreenshotRun)
        systemProperty("ashen_frontier.screenshotPlan", planFile.absolutePath)
        systemProperty("ashen_frontier.screenshotOutput", screenshotOutput.absolutePath)
    }
}

neoForge {
    unitTest {
        enable()
        testedMod.set(mods.getByName("ashen_frontier_world"))
    }
}

dependencies {
    testImplementation("com.mojang:datafixerupper:8.0.16")
}

val undergroundTests = sourceSets.create("undergroundTest") {
    java.srcDir(projectDir.parentFile.parentFile.resolve("src/undergroundTest/java"))
    compileClasspath += sourceSets.main.get().output + configurations.compileClasspath.get()
    runtimeClasspath += sourceSets.main.get().output + configurations.runtimeClasspath.get()
}

neoForge.mods.named("ashen_frontier_world") {
    sourceSet(undergroundTests)
}

val structures = sourceSets.create("structures") {
    java.srcDir(rootDir.resolve("tools/structures/src/main/java"))
    resources.srcDir(rootDir.resolve("tools/structures/src/main/resources"))
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
val structureGameTest = sourceSets.create("structureGameTest") {
    java.srcDir(rootDir.resolve("tools/structures/src/gametest/java"))
    resources.srcDir(rootDir.resolve("tools/structures/src/gametest/resources"))
    resources.srcDir(rootDir.resolve("tools/structures/fixtures/converted"))
    resources.srcDir(rootDir.resolve("tools/structures/fixtures/test-resources"))
    resources.exclude("conversion-report.json")
    compileClasspath += sourceSets.main.get().output + structures.output
    runtimeClasspath += sourceSets.main.get().output + structures.output
}
configurations[structures.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[structureGameTest.implementationConfigurationName].extendsFrom(configurations.implementation.get())
sourceSets.test {
    java.srcDir(rootDir.resolve("tools/structures/src/test/java"))
    resources.srcDir(rootDir.resolve("tools/structures/fixtures"))
    compileClasspath += structures.output
    runtimeClasspath += structures.output
}
tasks.test {
    systemProperty("ashen_frontier.structureFixturesPath", rootDir.resolve("tools/structures/fixtures").absolutePath)
}
neoForge {
    addModdingDependenciesTo(structures)
    addModdingDependenciesTo(structureGameTest)
    mods.named("ashen_frontier_world") {
        sourceSet(structures)
        sourceSet(structureGameTest)
    }
    runs.register("structureConvert") {
        data()
        systemProperty("ashen_frontier.buildingWorld", providers.gradleProperty("buildingWorld").map { rootDir.resolve(it).absolutePath }.orElse("").get())
        systemProperty("ashen_frontier.buildingNbt", providers.gradleProperty("buildingNbt").map { rootDir.resolve(it).absolutePath }.orElse("").get())
        for (key in listOf("buildingCorners", "buildingFront", "buildingName", "buildingKind", "buildingDamage")) {
            systemProperty("ashen_frontier.$key", providers.gradleProperty(key).orElse("").get())
        }
        systemProperty("ashen_frontier.buildingOutput", providers.gradleProperty("buildingOutput").map { rootDir.resolve(it).absolutePath }
            .orElse(rootDir.resolve("build/structure-cutouts").absolutePath).get())
        systemProperty("ashen_frontier.structureConfig", providers.gradleProperty("structureConfig").orElse("").get())
        systemProperty("ashen_frontier.ruinAuthoring", providers.gradleProperty("ruinAuthoring")
            .map { rootDir.resolve(it).absolutePath }.orElse("").get())
        systemProperty("ashen_frontier.ruinOutput", providers.gradleProperty("ruinOutput")
            .map { rootDir.resolve(it).absolutePath }.orElse("").get())
        systemProperty("ashen_frontier.majorFacilities", providers.gradleProperty("majorFacilities").orElse("").get())
        systemProperty("ashen_frontier.ruinPlacement", providers.gradleProperty("ruinPlacement")
            .map { rootDir.resolve(it).absolutePath }.orElse("").get())
        systemProperty("ashen_frontier.modularRuinConfig", providers.gradleProperty("modularRuinConfig")
            .map { rootDir.resolve(it).absolutePath }.orElse("").get())
        programArguments.addAll("--mod", "ashen_frontier_world", "--all",
                "--output", layout.buildDirectory.dir("structure-datagen").get().asFile.absolutePath)
    }
    runs.register("structureFixtures") {
        data()
        systemProperty("ashen_frontier.structureFixtures", rootDir.resolve("tools/structures/fixtures").absolutePath)
        programArguments.addAll("--mod", "ashen_frontier_world", "--all",
                "--output", layout.buildDirectory.dir("fixture-datagen").get().asFile.absolutePath)
    }
}

sourceSets.test {
    resources.srcDir(rootDir.resolve("tools/fixed-map/fixtures"))
}


// worldの水源統合検査だけで、既存coreの試験容器データを有効にする。
neoForge.runs.named("gameTestServer") {
    systemProperty("ashen_frontier.mapRestartFile", rootDir.resolve("build/map-restart/pinned.nbt").absolutePath)
    systemProperty("ashen_frontier.ruinRestartFile", rootDir.resolve("build/ruin-restart/collected.nbt").absolutePath)
    systemProperty("ashen_frontier.miningRockSurface", rootDir.resolve("tools/fixed-map/input/earth_003/mining_rock_surface.json").absolutePath)
    systemProperty("ashen_frontier.shelter003Input", rootDir.resolve("tools/structures/shelter/earth_003/input.json").absolutePath)
    systemProperty("ashen_frontier.generalRuinPerformance", providers.gradleProperty("generalRuinPerformance").orElse("false").get())
    systemProperty("ashen_frontier.testRecipes", "true")
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_world,ashen_frontier_water_placement,ashen_frontier_major_facilities,ashen_frontier_general_ruins,ashen_frontier_shelter,ashen_frontier_soil_surface")
}

neoForge.runs.register("soilSurfaceCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("soil-surface-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_soil_surface")
}

neoForge.runs.register("shelterCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("shelter-check"))
    systemProperty("ashen_frontier.shelter003Input", rootDir.resolve("tools/structures/shelter/earth_003/input.json").absolutePath)
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_shelter")
}

neoForge.runs.register("majorFacilityCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("major-facility-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_major_facilities")
}

neoForge.runs.register("generalRuinCheck") {
    systemProperty("ashen_frontier.generalRuinPerformance", providers.gradleProperty("generalRuinPerformance").orElse("false").get())
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("general-ruin-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_general_ruins")
    systemProperty("ashen_frontier.ruinRestartFile", rootDir.resolve("build/ruin-restart/collected.nbt").absolutePath)
}

neoForge.runs.register("generalRuinRestartCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("general-ruin-restart-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_ruin_restart")
    systemProperty("ashen_frontier.ruinRestartFile", rootDir.resolve("build/ruin-restart/collected.nbt").absolutePath)
}
tasks.named("runGeneralRuinRestartCheck") { mustRunAfter("runGeneralRuinCheck", "runGameTestServer") }

neoForge.runs.register("mapRestartCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("map-restart-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_map_restart")
    systemProperty("ashen_frontier.mapRestartFile", rootDir.resolve("build/map-restart/pinned.nbt").absolutePath)
}
tasks.named("runMapRestartCheck") { mustRunAfter("runGameTestServer") }

neoForge.runs.register("paneStructureCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("pane-structure-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_pane_structure")
}
