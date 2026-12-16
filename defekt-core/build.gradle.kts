plugins {
    id("module")
}

val generatedConfig = configurations.dependencyScope("generatedConfig")
val generatedConfigFiles = configurations.resolvable("generatedConfigFiles") {
    extendsFrom(generatedConfig)
}
val generatedDeprecations = configurations.dependencyScope("generatedDeprecations")
val generatedDeprecationsFiles = configurations.resolvable("generatedDeprecationsFiles") {
    extendsFrom(generatedDeprecations)
}

dependencies {
    api(projects.defektApi)
    implementation(projects.defektUtils)
    implementation(libs.snakeyaml.engine)
    implementation(libs.kotlin.reflect)

    generatedConfig(projects.defektRulesComments) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesComplexity) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesCoroutines) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesEmptyBlocks) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesExceptions) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesNaming) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesPerformance) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesPotentialBugs) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesStandardLibrary) { targetConfiguration = "generatedConfig" }
    generatedConfig(projects.defektRulesStyle) { targetConfiguration = "generatedConfig" }

    generatedDeprecations(projects.defektRulesComments) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesComplexity) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesCoroutines) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesEmptyBlocks) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesExceptions) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesLibraries) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesNaming) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesPerformance) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesPotentialBugs) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesRuleauthors) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesStandardLibrary) { targetConfiguration = "generatedDeprecations" }
    generatedDeprecations(projects.defektRulesStyle) { targetConfiguration = "generatedDeprecations" }

    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(testFixtures(projects.defektApi))
    testImplementation(libs.assertj.core)
}

val generateDefaultDefektConfig = tasks.register("generateDefaultDefektConfig") {
    inputs.files(generatedConfigFiles)
        .withPropertyName(generatedConfig.name)
        .withPathSensitivity(PathSensitivity.RELATIVE)

    val coreOutput = sourceSets.main.map { it.resources.srcDirs.single().resolve("default-defekt-config.yml") }
    val gradlePluginOutput = rootProject.layout.projectDirectory
        .file("defekt-gradle-plugin/src/main/resources/default-defekt-config.yml")
    outputs.file(coreOutput)
    outputs.file(gradlePluginOutput)

    doLast {
        val coreFile = coreOutput.get()
        coreFile.outputStream().use { outputStream ->
            outputStream.writer().use { writer ->
                writer.write(
                    """
                        config:
                          validation: true
                          warningsAsErrors: false
                          checkExhaustiveness: false
                          # when writing own rules with new properties, exclude the property path e.g.: ['my_rule_set', '.*>.*>[my_property]']
                          excludes: []
                        
                    """.trimIndent()
                )
                writer.flush()
                inputs.files.asFileTree.sorted().forEach {
                    outputStream.write('\n'.code)
                    it.inputStream().use { inputStream -> inputStream.copyTo(outputStream) }
                }
            }
        }
        coreFile.copyTo(gradlePluginOutput.asFile, overwrite = true)
    }
}

val generateDeprecationList = tasks.register("generateDeprecationList") {
    inputs.files(generatedDeprecationsFiles)
        .withPropertyName(generatedDeprecations.name)
        .withPathSensitivity(PathSensitivity.RELATIVE)

    val output = sourceSets.main.map { it.resources.srcDirs.single().resolve("deprecation.properties") }
    outputs.file(output)

    doLast {
        output.get().outputStream().use { outputStream ->
            inputs.files.asFileTree.sorted().forEach {
                it.inputStream().use { inputStream -> inputStream.copyTo(outputStream) }
            }
        }
    }
}

tasks.processResources {
    inputs.files(generateDefaultDefektConfig, generateDeprecationList)
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

tasks.sourcesJar {
    inputs.files(generateDefaultDefektConfig, generateDeprecationList)
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
