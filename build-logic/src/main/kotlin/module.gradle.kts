import com.gradle.develocity.agent.gradle.test.DevelocityTestConfiguration
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("packaging")
    kotlin("jvm")
    id("jacoco")
    id("com.gradleup.tapmoc")
}

val versionCatalog = versionCatalogs.named("libs")

jacoco.toolVersion = versionCatalog.findVersion("jacoco").get().requiredVersion

tasks.withType<Test>().configureEach {
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
    systemProperty("junit.jupiter.testinstance.lifecycle.default", "per_class")
    systemProperty("junit.platform.discovery.issue.severity.critical", "INFO")

    maxHeapSize = "3g"

    testLogging {
        events = setOf(
            TestLogEvent.FAILED,
            TestLogEvent.STANDARD_ERROR,
            TestLogEvent.STANDARD_OUT,
            TestLogEvent.SKIPPED,
        )
        exceptionFormat = TestExceptionFormat.FULL
        showExceptions = true
        showCauses = true
        showStackTraces = true
    }

    configure<JacocoTaskExtension> {
        excludes = listOf("org.jetbrains.kotlin.fir.analysis.diagnostics.FirErrors")
    }

    configure<DevelocityTestConfiguration> {
        testRetry {
            if (providers.environmentVariable("CI").isPresent) {
                maxRetries = 3
                maxFailures = 20
            }
        }
        predictiveTestSelection {
            enabled = providers.gradleProperty("enablePTS").map(String::toBooleanStrict)
        }
    }
}

kotlin {
    compilerOptions {
        extraWarnings = true
        allWarningsAsErrors = providers.gradleProperty("warningsAsErrors").orNull.toBoolean()

        jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
        freeCompilerArgs.add("-Xreturn-value-checker=check")

        if (project.name != "defekt-gradle-plugin") {
            // progressive mode only applies to modules targeting the latest language version
            progressiveMode = true

            freeCompilerArgs.add("-Xstrict-equality-for-structural-classes")
        }
    }
}

testing {
    suites {
        withType<JvmTestSuite> {
            useJUnitJupiter(versionCatalog.findVersion("junit").get().requiredVersion)
        }
    }
}

val jvmForCompilation = 27
val jvmTarget = 17

tapmoc {
    java(jvmTarget)
}

tasks.withType<JavaCompile>().configureEach {
    javaCompiler = javaToolchains.compilerFor {
        languageVersion = JavaLanguageVersion.of(jvmForCompilation)
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    kotlinJavaToolchain.toolchain.use(
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(jvmForCompilation)
        }
    )
    compilerOptions.jvmTarget = JvmTarget.fromTarget(jvmTarget.toString())
}

java {
    withSourcesJar()
    if (project.name != "defekt-gradle-plugin") {
        // gradle plugin uses separate kotlin gradle api versions for compile and test runtime
        consistentResolution {
            useCompileClasspathVersions()
        }
    }
}
