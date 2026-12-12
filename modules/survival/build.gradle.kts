plugins { id("ashenfrontier.mod") }

for (module in listOf("world", "climate")) {
    val dependency = ":$module:${project.name}"
    evaluationDependsOn(dependency)
    dependencies { implementation(project(dependency)) }
    neoForge.mods.register("ashen_frontier_$module") { sourceSet(project(dependency).sourceSets.main.get()) }
}

val primitiveFixtureProject = ":primitive:${project.name}"
evaluationDependsOn(primitiveFixtureProject)
neoForge.mods.register("ashen_frontier_primitive") { sourceSet(project(primitiveFixtureProject).sourceSets.main.get()) }
val agricultureFixtureProject = ":agriculture:${project.name}"
evaluationDependsOn(agricultureFixtureProject)
neoForge.mods.register("ashen_frontier_agriculture") { sourceSet(project(agricultureFixtureProject).sourceSets.main.get()) }
val armoryFixtureProject = ":armory:${project.name}"
evaluationDependsOn(armoryFixtureProject)
neoForge.mods.register("ashen_frontier_armory") { sourceSet(project(armoryFixtureProject).sourceSets.main.get()) }
neoForge.runs.configureEach {
    if (name == "gameTestServer" || name == "majorMaterialCheck") loadedMods.set(neoForge.mods)
    else loadedMods.set(neoForge.mods.filter {
        it.name != "ashen_frontier_primitive" && it.name != "ashen_frontier_agriculture" && it.name != "ashen_frontier_armory"
    })
}

neoForge.runs.named("gameTestServer") {
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_survival,ashen_frontier_major_materials")
}
neoForge.runs.register("majorMaterialCheck") {
    type = "gameTestServer"
    gameDirectory.set(layout.buildDirectory.dir("major-material-check"))
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_major_materials")
}

neoForge.runs.configureEach {
    if (name == "gameTestServer" || name == "majorMaterialCheck")
        systemProperty("ashen_frontier.naturalWoodInput", rootDir.resolve("tools/structures/natural-wood/input.json").absolutePath)
}
