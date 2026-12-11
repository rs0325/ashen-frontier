import java.util.Properties

// 全モジュールをまとめて読み込む開発起動用プロジェクト（例: :dev:1.21.1）へ適用する設定。
plugins {
    java
    id("net.neoforged.moddev")
}

repositories {
    maven("https://maven.blamejared.com")
    maven("https://repo.sleeping.town")
}

val minecraftVersion = project.name
val mc = Properties().apply {
    rootDir.resolve("gradle/versions/$minecraftVersion.properties").reader().use(::load)
}

java.toolchain.languageVersion = JavaLanguageVersion.of(mc.getProperty("java_version"))
tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }
tasks.jar { enabled = false }

val modProjects = rootProject.childProjects.values
    .filter { it.name != "dev" }
    .sortedBy { if (it.name == "core") "" else it.name }
    .mapNotNull { it.childProjects[minecraftVersion] }

val modIds = mutableListOf<String>()
modProjects.forEach { modProject ->
    val modId = "ashen_frontier_${modProject.parent!!.name}"
    modIds += modId
    evaluationDependsOn(modProject.path)
    dependencies { implementation(project(modProject.path)) }
    neoForge.mods.register(modId) {
        sourceSet(modProject.sourceSets.main.get())
    }
}

val checkSourceSet = sourceSets.create("check") {
    java.srcDir(rootDir.resolve("dev/src/check/java"))
    resources.srcDir(rootDir.resolve("dev/src/check/resources"))
}
configurations[checkSourceSet.implementationConfigurationName].extendsFrom(configurations.implementation.get())
configurations[checkSourceSet.runtimeOnlyConfigurationName].extendsFrom(configurations.runtimeOnly.get())
tasks.named("check") { dependsOn(checkSourceSet.classesTaskName) }

neoForge {
    version = mc.getProperty("neoforge_version")
    parchment {
        minecraftVersion = mc.getProperty("parchment_minecraft_version")
        mappingsVersion = mc.getProperty("parchment_mappings_version")
    }
    addModdingDependenciesTo(checkSourceSet)
    val checkMod = mods.register("ashen_frontier_dev_check") {
        sourceSet(checkSourceSet)
    }
    val expectedMods = modIds.joinToString(",")
    runs {
        register("client") {
            client()
            systemProperty("ashen_frontier.testRecipes",
                providers.gradleProperty("recipeTestFixture").orElse("false").get())
            loadedMods.set(provider { mods.filter { it.name != checkMod.name } })
        }
        register("server") {
            server()
            systemProperty("ashen_frontier.testRecipes",
                providers.gradleProperty("recipeTestFixture").orElse("false").get())
            loadedMods.set(provider { mods.filter { it.name != checkMod.name } })
        }
        register("modLoadCheck") {
            type = "gameTestServer"
            disableIdeRun()
            sourceSet.set(checkSourceSet)
            gameDirectory.set(layout.buildDirectory.dir("mod-load-check"))
            systemProperty("neoforge.enabledGameTestNamespaces", "ashen_frontier_dev_check")
            systemProperty("ashen_frontier.expectedMods", expectedMods)
            loadedMods.set(mods)
        }
    }
}
