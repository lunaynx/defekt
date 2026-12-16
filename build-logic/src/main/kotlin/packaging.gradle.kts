plugins {
    id("java-library")
    id("com.vanniktech.maven.publish")
}

val signingKey = providers.gradleProperty("signingInMemoryKey").orNull
if (signingKey.isNullOrBlank()) {
    logger.info("Signing disabled as the GPG key was not found")
} else {
    logger.info("GPG Key found - Signing enabled")
}

mavenPublishing {
    publishToMavenCentral()
    if (!signingKey.isNullOrBlank()) {
        signAllPublications()
    }
    pom {
        description = "Kotlin compiler plugin for static code analysis"
        name = "defekt"
        url = "https://github.com/lunaynx/defekt"
        licenses {
            license {
                name = "The Apache Software License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                distribution = "repo"
            }
        }
        developers {
            developer {
                id = "lunaynx"
                name = "defekt contributors"
                url = "https://github.com/lunaynx/defekt"
            }
        }
        scm {
            url = "https://github.com/lunaynx/defekt"
        }
    }
}
