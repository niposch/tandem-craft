plugins {
    `java-library`
    id("dev.kikugie.stonecutter")
    id("dev.isxander.modstitch.base")
}

fun prop(name: String): String? =
    findProperty(name)?.toString()?.takeUnless { it.isBlank() }

val mcVersion = prop("mcVersion") ?: error("mcVersion property is required")
val propModVersion = prop("modVersion") ?: "0.1.0-alpha.1"
val propModId = prop("modId") ?: "tandemcraft"
val propModName = prop("modName") ?: "Tandem Craft"
val loader = when {
    modstitch.isLoom -> "fabric"
    modstitch.isModDevGradle -> "neoforge"
    else -> error("Unsupported modstitch platform")
}

version = "$propModVersion+$mcVersion-$loader"
group = prop("modGroup") ?: "dev.tandemcraft"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    withSourcesJar()
}

repositories {
    mavenLocal()
    mavenCentral()
    maven("https://maven.neoforged.net/releases/")
    maven("https://maven.fabricmc.net/")
    maven("https://maven.isxander.dev/releases")
    maven("https://maven.quiltmc.org/repository/release")
    maven("https://api.modrinth.com/maven") {
        content {
            includeGroup("maven.modrinth")
        }
    }
    maven("https://maven.parchmentmc.org")
}

modstitch {
    minecraftVersion = mcVersion

    parchment {
        prop("parchment.version")?.let { mappingsVersion = it }
        prop("parchment.minecraft")?.let { minecraftVersion = it }
    }

    metadata {
        modId = propModId
        modName = propModName
        modVersion = project.version.toString()
        modGroup = project.group.toString()
        modLicense = prop("modLicense") ?: "LGPL-3.0-or-later"
        modAuthor = prop("modAuthor") ?: "Tandem Craft Contributors"
        modDescription = prop("modDescription") ?: ""

        prop("packFormat")?.let { replacementProperties.put("pack_format", it) }
        prop("meta.mcDep")?.let { replacementProperties.put("mc", it) }
        prop("meta.loaderDep")?.let { replacementProperties.put("loaderVersion", it) }
    }

    mixin {
        addMixinsToModManifest = true
        configs.register("tandemcraft")
        if (prop("deps.sodium") != null) {
            configs.register("tandemcraft-compat.sodium")
        }
        if (prop("deps.distantHorizons") != null) {
            configs.register("tandemcraft-compat.distanthorizons")
        }
        configs.register("tandemcraft-compat.iris")
    }

    loom {
        prop("deps.fabricLoader")?.let { fabricLoaderVersion = it }
    }

    moddevgradle {
        prop("deps.neoForge")?.let { neoForgeVersion = it }
        defaultRuns()
        onEnable {
            extensions.configure<net.neoforged.moddevgradle.dsl.NeoForgeExtension>("neoForge") {
                runs {
                    create("integrationTest") {
                        client()
                        gameDirectory.set(layout.projectDirectory.dir("run-test"))
                        systemProperty("tandemcraft.integrationTest", "true")
                    }
                    if (prop("deps.distantHorizons") != null) {
                        create("clientDH") {
                            client()
                            gameDirectory.set(layout.projectDirectory.dir("run-dh"))
                        }
                        create("integrationTestDH") {
                            client()
                            gameDirectory.set(layout.projectDirectory.dir("run-test-dh"))
                            systemProperty("tandemcraft.integrationTest", "true")
                            systemProperty("tandemcraft.integrationTest.dh", "true")
                            if (project.findProperty("dhVisualOnly") == "true") {
                                systemProperty("tandemcraft.integrationTest.dhVisualOnly", "true")
                            }
                        }
                    }
                }
            }
        }
    }
}

stonecutter {
    constants {
        put("fabric", modstitch.isLoom)
        put("neoforge", modstitch.isModDevGradleRegular)
        put("sodium", prop("deps.sodium") != null)
    }
}

dependencies {
    // Controlify fork (published to mavenLocal from ../Controlify)
    // Exclude optional compat mods (iris, reeses-sodium-options, etc.) from Controlify's POM
    prop("deps.controlify")?.let { controlifyVer ->
        val fullVer = "$controlifyVer+${stonecutter.current.project}"
        modstitchModCompileOnly("dev.isxander:controlify:$fullVer") {
            exclude(group = "maven.modrinth")
        }
        modstitchModLocalRuntime("dev.isxander:controlify:$fullVer") {
            exclude(group = "maven.modrinth")
        }
    }

    // YetAnotherConfigLib (required at runtime by Controlify)
    prop("deps.yacl")?.let { yaclVer ->
        modstitchModLocalRuntime("dev.isxander:yet-another-config-lib:$yaclVer") {
            exclude(group = "thedarkcolour")
        }
    }

    // Sodium (primary Milestone 1 renderer target)
    // Sodium 0.8 NeoForge is a two-layer mod (outer service/workarounds jar + inner *-mod.jar).
    // We extract the inner *-mod.jar for compileOnly, and copy the unmodified outer jar into
    // run/mods/ before runClient so NeoForge's service locator loads both layers identically to production.
    prop("deps.sodium")?.let { sodiumVer ->
        val sodiumOuter = configurations.create("sodiumOuter") {
            isTransitive = false
        }
        dependencies.add(sodiumOuter.name, "maven.modrinth:sodium:$sodiumVer")

        val extractSodiumInnerJar = tasks.register<Sync>("extractSodiumInnerJar") {
            from(provider {
                sodiumOuter.files.map { zipTree(it) }
            }) {
                include("META-INF/jarjar/*sodium*-mod.jar")
                eachFile { path = name }
                includeEmptyDirs = false
            }
            into(layout.buildDirectory.dir("tmp/sodium-compile"))
        }

        val syncDevRuntimeMods = tasks.register<Sync>("syncDevRuntimeMods") {
            from(sodiumOuter)
            into(layout.projectDirectory.dir("run/mods"))
        }

        val syncIntegrationTestMods = tasks.register<Sync>("syncIntegrationTestMods") {
            from(sodiumOuter)
            into(layout.projectDirectory.dir("run-test/mods"))
        }

        val prepareIntegrationTestConfig = tasks.register("prepareIntegrationTestConfig") {
            dependsOn(syncIntegrationTestMods)
            val runTestDir = layout.projectDirectory.dir("run-test").asFile
            doLast {
                val configDir = runTestDir.resolve("config")
                configDir.mkdirs()
                // Disable NeoForge's early splash window so automated tests never pop up a window or steal focus.
                configDir.resolve("fml.toml").writeText(
                    """
                    disableConfigWatcher = false
                    earlyWindowControl = false
                    maxThreads = -1
                    versionCheck = false
                    disableOptimizedDFU = true
                    """.trimIndent() + "\n"
                )
                // Mute audio, disable pause-on-lost-focus, skip accessibility onboarding, use deterministic 1280x720 viewport.
                runTestDir.resolve("options.txt").writeText(
                    """
                    soundCategory_master:0.0
                    pauseOnLostFocus:false
                    onboardAccessibility:false
                    narrator:0
                    tutorialStep:none
                    overrideWidth:1280
                    overrideHeight:720
                    renderDistance:4
                    simulationDistance:4
                    maxFps:120
                    fullscreen:false
                    """.trimIndent() + "\n"
                )
            }
        }

        compileOnly(files(extractSodiumInnerJar.map { task ->
            fileTree(task.destinationDir) { include("*.jar") }
        }))

        tasks.matching { it.name == "runClient" || it.name == "prepareClientRun" }.configureEach {
            dependsOn(syncDevRuntimeMods)
        }

        tasks.matching { it.name == "runIntegrationTest" || it.name == "prepareIntegrationTestRun" }.configureEach {
            dependsOn(prepareIntegrationTestConfig)
        }
    }

    // Distant Horizons (optional Milestone 2 RenderExtension; compileOnly so DH is never required at runtime)
    prop("deps.distantHorizons")?.let { dhVer ->
        val dhRuntime = configurations.create("distantHorizonsRuntime") {
            isTransitive = false
        }
        dependencies.add(dhRuntime.name, "maven.modrinth:distanthorizons:$dhVer")
        compileOnly("maven.modrinth:distanthorizons:$dhVer")

        val syncDevDHMods = tasks.register<Sync>("syncDevDHMods") {
            configurations.findByName("sodiumOuter")?.let { from(it) }
            from(dhRuntime)
            into(layout.projectDirectory.dir("run-dh/mods"))
        }

        tasks.matching { it.name == "runClientDH" || it.name == "prepareClientDHRun" }.configureEach {
            dependsOn(syncDevDHMods)
        }

        val syncIntegrationTestDHMods = tasks.register<Sync>("syncIntegrationTestDHMods") {
            configurations.findByName("sodiumOuter")?.let { from(it) }
            from(dhRuntime)
            into(layout.projectDirectory.dir("run-test-dh/mods"))
        }

        val prepareIntegrationTestDHConfig = tasks.register("prepareIntegrationTestDHConfig") {
            dependsOn(syncIntegrationTestDHMods)
            val runTestDir = layout.projectDirectory.dir("run-test-dh").asFile
            doLast {
                val configDir = runTestDir.resolve("config")
                configDir.mkdirs()
                configDir.resolve("fml.toml").writeText(
                    """
                    disableConfigWatcher = false
                    earlyWindowControl = false
                    maxThreads = -1
                    versionCheck = false
                    disableOptimizedDFU = true
                    """.trimIndent() + "\n"
                )
                runTestDir.resolve("options.txt").writeText(
                    """
                    soundCategory_master:0.0
                    pauseOnLostFocus:false
                    onboardAccessibility:false
                    narrator:0
                    tutorialStep:none
                    overrideWidth:1280
                    overrideHeight:720
                    renderDistance:4
                    simulationDistance:4
                    maxFps:120
                    fullscreen:false
                    """.trimIndent() + "\n"
                )
            }
        }

        tasks.matching { it.name == "runIntegrationTestDH" || it.name == "prepareIntegrationTestDHRun" }.configureEach {
            dependsOn(prepareIntegrationTestDHConfig)
        }
    }

    // Unit testing (pure-Java core subsystems: layout math, context stack, state isolation)
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.named<ProcessResources>("generateModMetadata") {
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    dependsOn("stonecutterGenerate")
}

modstitch.moddevgradle {
    modstitch.onEnable {
        tasks.named("createMinecraftArtifacts") {
            dependsOn("stonecutterGenerate")
        }
    }
}
