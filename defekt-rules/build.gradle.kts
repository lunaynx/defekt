plugins {
    id("module")
}

dependencies {
    runtimeOnly(projects.defektRulesComplexity)
    runtimeOnly(projects.defektRulesCoroutines)
    runtimeOnly(projects.defektRulesComments)
    runtimeOnly(projects.defektRulesEmptyBlocks)
    runtimeOnly(projects.defektRulesPotentialBugs)
    runtimeOnly(projects.defektRulesExceptions)
    runtimeOnly(projects.defektRulesNaming)
    runtimeOnly(projects.defektRulesPerformance)
    runtimeOnly(projects.defektRulesStandardLibrary)
    runtimeOnly(projects.defektRulesStyle)

    testImplementation(projects.defektRulesComplexity)
    testImplementation(projects.defektRulesCoroutines)
    testImplementation(projects.defektRulesComments)
    testImplementation(projects.defektRulesEmptyBlocks)
    testImplementation(projects.defektRulesPotentialBugs)
    testImplementation(projects.defektRulesExceptions)
    testImplementation(projects.defektRulesNaming)
    testImplementation(projects.defektRulesPerformance)
    testImplementation(projects.defektRulesStandardLibrary)
    testImplementation(projects.defektRulesStyle)
    testImplementation(libs.assertj.core)
    testImplementation(libs.classgraph)
    testImplementation(libs.kotlin.compilerEmbeddable)
    testImplementation(projects.defektApi)
}
