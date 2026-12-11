plugins { id("ashenfrontier.mod") }

val survivalDependency = ":survival:${project.name}"
evaluationDependsOn(survivalDependency)
dependencies { implementation(project(survivalDependency)) }
neoForge.mods.register("ashen_frontier_survival") { sourceSet(project(survivalDependency).sourceSets.main.get()) }

// world・climateへはコンパイル依存しない（実行時のみsurvivalの前提モジュールとして読み込む）。
for (runtimeModule in listOf("world", "climate")) {
    val runtimeProject = ":$runtimeModule:${project.name}"
    evaluationDependsOn(runtimeProject)
    dependencies { runtimeOnly(project(runtimeProject)) }
    neoForge.mods.register("ashen_frontier_$runtimeModule") { sourceSet(project(runtimeProject).sourceSets.main.get()) }
}

neoForge.runs.named("gameTestServer") {
    systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_fauna")
}
