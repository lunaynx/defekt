import org.semver4j.Semver

val releaseArtifacts = configurations.dependencyScope("releaseArtifacts")
val releaseAssetFiles = configurations.resolvable("releaseAssetFiles") {
    extendsFrom(releaseArtifacts)
}

val releaseTag = providers.provider { "v${project.version}" }

tasks.register<GithubReleaseTask>("githubRelease") {
    group = "publishing"
    description = "Creates the GitHub release"

    token.set(providers.gradleProperty("github.token"))
    owner.set("lunaynx")
    repositoryName.set("defekt")
    tagName.set(releaseTag)
    releaseName.set(releaseTag)
    targetCommitish.set("main")
    body.set("defekt release")
    prerelease.set(true)
    releaseAssets.from(releaseAssetFiles)
}

fun updateVersion(increment: (Semver) -> Semver) {
    val versionsFile = file("$rootDir/build-logic/src/main/kotlin/Versions.kt")
    val newContent = versionsFile.readLines()
        .joinToString("\n") {
            if (it.contains("const val DEFEKT: String")) {
                val oldVersion = it.substringAfter("\"").substringBefore("\"")
                val newVersion = Semver(oldVersion).let(increment)
                println("Next release: $newVersion")
                """    const val DEFEKT: String = "$newVersion""""
            } else {
                it
            }
        }
    versionsFile.writeText("$newContent\n")
}

tasks {
    register("incrementPatch") {
        notCompatibleWithConfigurationCache("cannot serialize Gradle script object references")
        doLast { updateVersion { it.nextPatch() } }
    }
    register("incrementMinor") {
        notCompatibleWithConfigurationCache("cannot serialize Gradle script object references")
        doLast { updateVersion { it.nextMinor() } }
    }
    register("incrementMajor") {
        notCompatibleWithConfigurationCache("cannot serialize Gradle script object references")
        doLast { updateVersion { it.nextMajor() } }
    }
}
