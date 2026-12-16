rootProject.name = "build-logic"

plugins {
    id("com.gradle.develocity") version "4.6.2"
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        gradlePluginPortal()
    }

    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

val isCiBuild = providers.environmentVariable("CI").isPresent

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
