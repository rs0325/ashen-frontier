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
