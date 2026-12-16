rootProject.name = "defekt-gradle-plugin"

pluginManagement {
    includeBuild("../build-logic")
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
                includeGroup("androidx.databinding")
                includeGroup("com.google.testing.platform")
            }
        }
        mavenCentral()
    }

    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

plugins {
    id("com.gradle.develocity") version "4.6.2"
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
