plugins {
    id("ashenfrontier.mod")
}

val primitive = ":primitive:${project.name}"
evaluationDependsOn(primitive)
dependencies {
    implementation(project(primitive))
    testImplementation("com.google.code.gson:gson:2.10.1")
}
neoForge.mods.register("ashen_frontier_primitive") {
    sourceSet(project(primitive).sourceSets.main.get())
}

val kinetics = ":kinetics:${project.name}"
evaluationDependsOn(kinetics)
dependencies { implementation(project(kinetics)) }
neoForge.mods.register("ashen_frontier_kinetics") {
    sourceSet(project(kinetics).sourceSets.main.get())
}

// 一貫無人加工ライン統合GameTest用の実行時fixture（配布時の必須依存にはしない）
val agricultureFixture = ":agriculture:${project.name}"
evaluationDependsOn(agricultureFixture)
neoForge.mods.register("ashen_frontier_agriculture") {
    sourceSet(project(agricultureFixture).sourceSets.main.get())
}
neoForge.runs.configureEach {
    if (name == "gameTestServer") loadedMods.set(neoForge.mods)
    else loadedMods.set(neoForge.mods.filter { it.name != "ashen_frontier_agriculture" })
}
