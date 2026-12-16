rootProject.name = "defekt"

pluginManagement {
    includeBuild("build-logic")
    // re-enable in phase 2 once defekt-gradle-plugin is ported to KotlinCompilerPluginSupportPlugin
    // includeBuild("defekt-gradle-plugin")
}

// modules are re-enabled incrementally across phases 2-3 as each is ported to FIR
include("defekt-utils")
// include("defekt-api")
// include("defekt-fir-utils")
// include("defekt-metrics")
// include("defekt-suppressors")
// include("defekt-core")
// include("defekt-compiler-plugin")
// include("defekt-report-sarif")
// include("defekt-generator")
// includeBuild("defekt-gradle-plugin")
// include("defekt-rules")
// include("defekt-rules-comments")
// include("defekt-rules-complexity")
// include("defekt-rules-coroutines")
// include("defekt-rules-empty-blocks")
// include("defekt-rules-exceptions")
// include("defekt-rules-libraries")
// include("defekt-rules-naming")
// include("defekt-rules-performance")
// include("defekt-rules-potential-bugs")
// include("defekt-rules-ruleauthors")
// include("defekt-rules-standard-library")
// include("defekt-rules-style")
// include("defekt-test")
// include("defekt-test-assertj")
// include("defekt-test-utils")

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
enableFeaturePreview("STABLE_CONFIGURATION_CACHE")

plugins {
    id("com.gradle.develocity") version "4.6.2"
    id("com.gradle.common-custom-user-data-gradle-plugin") version "2.8.0"
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
    id("com.autonomousapps.build-health") version "3.21.0"
    // kotlin plugin must be on the classpath to support build-health analysis
    id("org.jetbrains.kotlin.jvm") version "2.5.0" apply false
}

val isCiBuild = providers.environmentVariable("CI").isPresent

develocity {
    buildScan {
        if (!gradle.startParameter.isBuildScan) {
            server = "https://community.develocity.cloud"
            projectId = "defekt"
            publishing.onlyIf { it.isAuthenticated }
        }

        uploadInBackground = !isCiBuild
    }
}

// keep buildCache config in sync across root, build-logic, and defekt-gradle-plugin
buildCache {
    local {
        isEnabled = !isCiBuild
    }
    remote(develocity.buildCache) {
        server = "https://community.develocity.cloud"
        isEnabled = true
        isPush = isCiBuild
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        exclusiveContent {
            forRepository {
                google()
            }
            filter {
                includeGroupAndSubgroups("com.android")
            }
        }
        mavenCentral()
    }
}
