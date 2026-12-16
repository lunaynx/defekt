package dev.defekt.gradle

import dev.defekt.gradle.internal.BuildConfig
import io.github.detekt.sarif4k.SarifSerializer
import org.assertj.core.api.Assertions.assertThat
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

class DefektGradlePluginTestKitSpec {

    @Test
    fun `configures DSL, generates config, updates baseline, and produces SARIF with configuration cache`(
        @TempDir projectDir: Path,
    ) {
        projectDir.resolve("gradle.properties").writeText(
            """
            kotlin.stdlib.default.dependency=false
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        projectDir.resolve("settings.gradle.kts").writeText(
            """
            rootProject.name = "sample-defekt-project"
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        projectDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("jvm")
                id("dev.defekt")
            }

            defekt {
                buildUponDefaultConfig.set(true)
                allRules.set(false)
                baseline.set(layout.projectDirectory.file("config/defekt/baseline.xml"))
                error("MagicNumber", "PotentialBugs")
                warning("MaxLineLength")
                info("TodoComment")
                disable("WildcardImport")
                sarifReport.set(layout.buildDirectory.file("reports/defekt/custom.sarif"))
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )

        val findingsDir = projectDir.resolve("build/defekt/jvm/main/findings").createDirectories()
        findingsDir.resolve("sample.findings.json").writeText(
            """
            [
              {"baselineId":"MagicNumber:Main.kt${'$'}Main.run","ruleId":"MagicNumber","ruleSetId":"style","filePath":"src/main/kotlin/Main.kt","fileName":"Main.kt","signature":"Main.run","message":"Magic number 7","line":3,"column":12,"endLine":3,"endColumn":13,"startOffset":24,"endOffset":25,"severity":"Error","baselined":false}
            ]
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )

        val dryRun = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments("defektBaseline", "--dry-run")
            .build()

        assertThat(dryRun.output)
            .contains(":compileKotlin SKIPPED")
            .contains(":compileTestKotlin SKIPPED")
            .contains(":defektBaseline SKIPPED")

        val generateResult = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(
                "defektGenerateConfig",
                "defektBaseline",
                "defektSarifReport",
                "-x",
                "compileKotlin",
                "-x",
                "compileTestKotlin",
                "--configuration-cache",
            )
            .build()

        assertThat(generateResult.task(":defektGenerateConfig")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(generateResult.task(":defektBaseline")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(generateResult.task(":defektSarifReport")?.outcome).isEqualTo(TaskOutcome.SUCCESS)

        val configText = projectDir.resolve("config/defekt/defekt.yml").readText(StandardCharsets.UTF_8)
        assertThat(configText).contains("validation: true")

        val baselineText = projectDir.resolve("config/defekt/baseline.xml").readText(StandardCharsets.UTF_8)
        assertThat(baselineText)
            .contains("<SmellBaseline>")
            .contains("<ID>MagicNumber:Main.kt${'$'}Main.run</ID>")

        val sarifText = projectDir.resolve("build/reports/defekt/custom.sarif").readText(StandardCharsets.UTF_8)
        val sarif = SarifSerializer.fromJson(sarifText)
        assertThat(sarif.runs.single().results).hasSize(1)
        assertThat(sarif.runs.single().results?.single()?.ruleID).isEqualTo("defekt.style.MagicNumber")

        // verify repeating the same invocation reuses the stored configuration cache entry cleanly
        val cachedRun = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(
                "defektGenerateConfig",
                "defektBaseline",
                "defektSarifReport",
                "-x",
                "compileKotlin",
                "-x",
                "compileTestKotlin",
                "--configuration-cache",
            )
            .build()

        assertThat(cachedRun.output).contains("Reusing configuration cache")
        assertThat(cachedRun.task(":defektSarifReport")?.outcome).isEqualTo(TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun `ReportMergeTask merges subproject SARIF files with configuration cache`(@TempDir projectDir: Path) {
        projectDir.resolve("gradle.properties").writeText(
            """
            kotlin.stdlib.default.dependency=false
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        projectDir.resolve("settings.gradle.kts").writeText(
            """
            rootProject.name = "multi-module-sarif"
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        projectDir.resolve("build.gradle.kts").writeText(
            """
            import dev.defekt.gradle.report.ReportMergeTask

            plugins {
                id("dev.defekt")
            }

            tasks.register<ReportMergeTask>("mergeSarif") {
                input.from(
                    layout.projectDirectory.file("sub1.sarif.json"),
                    layout.projectDirectory.file("sub2.sarif.json"),
                )
                output.set(layout.buildDirectory.file("reports/merged.sarif"))
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        projectDir.resolve("sub1.sarif.json").writeText(readResource("/input_1.sarif.json"), StandardCharsets.UTF_8)
        projectDir.resolve("sub2.sarif.json").writeText(readResource("/input_2.sarif.json"), StandardCharsets.UTF_8)

        val result = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments("mergeSarif", "--configuration-cache")
            .build()

        assertThat(result.task(":mergeSarif")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val merged = SarifSerializer.fromJson(
            projectDir.resolve("build/reports/merged.sarif").readText(StandardCharsets.UTF_8)
        )
        assertThat(merged.runs.single().results).hasSize(6)
    }

    @Test
    fun `runs built-in and custom defektPlugins rules inside kotlinc with error promotion and baseline`(
        @TempDir projectDir: Path,
    ) {
        val version = BuildConfig.DEFEKT_VERSION
        val localCompilerPluginJar = Path.of(
            System.getProperty("user.home"),
            ".m2/repository/dev/defekt/defekt-compiler-plugin/$version/defekt-compiler-plugin-$version.jar",
        )
        assumeTrue(
            localCompilerPluginJar.exists(),
            "Skipping end-to-end compilation test because $localCompilerPluginJar is not published to mavenLocal.",
        )

        projectDir.resolve("settings.gradle.kts").writeText(
            """
            rootProject.name = "e2e-defekt-sample"
            include(":custom-rules")
            include(":app")
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )

        val customRulesDir = projectDir.resolve("custom-rules").createDirectories()
        customRulesDir.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("jvm")
            }

            repositories {
                mavenLocal()
                mavenCentral()
            }

            dependencies {
                compileOnly("dev.defekt:defekt-api:$version")
                compileOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.5.0")
            }
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        customRulesDir.resolve("src/main/kotlin/example/custom/CustomRules.kt").apply {
            val _ = parent.createDirectories()
            writeText(
                """
                package example.custom

                import dev.defekt.api.ActiveByDefault
                import dev.defekt.api.Config
                import dev.defekt.api.Rule
                import dev.defekt.api.RuleName
                import dev.defekt.api.RuleSet
                import dev.defekt.api.RuleSetId
                import dev.defekt.api.RuleSetProvider
                import org.jetbrains.kotlin.fir.declarations.FirNamedFunction

                @ActiveByDefault(since = "1.0.0")
                class ForbiddenGreeting(config: Config) : Rule(config, "Flags functions named forbiddenGreeting.") {
                    override val ruleName: RuleName = RuleName("ForbiddenGreeting")

                    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
                        super.visitNamedFunction(namedFunction)
                        if (namedFunction.name.asString() == "forbiddenGreeting") {
                            report(namedFunction, "Do not declare forbiddenGreeting.")
                        }
                    }
                }

                @ActiveByDefault(since = "1.0.0")
                class CustomRuleSetProvider : RuleSetProvider {
                    override val ruleSetId: RuleSetId = RuleSetId("customrules")

                    override fun instance(): RuleSet = RuleSet(
                        id = ruleSetId,
                        rules = listOf(::ForbiddenGreeting),
                    )
                }
                """.trimIndent() + "\n",
                StandardCharsets.UTF_8,
            )
        }
        customRulesDir.resolve("src/main/resources/META-INF/services/dev.defekt.api.RuleSetProvider").apply {
            val _ = parent.createDirectories()
            writeText("example.custom.CustomRuleSetProvider\n", StandardCharsets.UTF_8)
        }
        customRulesDir.resolve("src/main/resources/config/config.yml").apply {
            val _ = parent.createDirectories()
            writeText(
                """
                customrules:
                  active: true
                  ForbiddenGreeting:
                    active: true
                """.trimIndent() + "\n",
                StandardCharsets.UTF_8,
            )
        }

        val appDir = projectDir.resolve("app").createDirectories()
        val appBuildFile = appDir.resolve("build.gradle.kts")
        fun writeAppBuild(promoteUnsafeCall: Boolean, useBaseline: Boolean) {
            appBuildFile.writeText(
                buildString {
                    appendLine("plugins {")
                    appendLine("    kotlin(\"jvm\")")
                    appendLine("    id(\"dev.defekt\")")
                    appendLine("}")
                    appendLine()
                    appendLine("repositories {")
                    appendLine("    mavenLocal()")
                    appendLine("    mavenCentral()")
                    appendLine("}")
                    appendLine()
                    appendLine("dependencies {")
                    appendLine("    defektPlugins(project(\":custom-rules\"))")
                    appendLine("}")
                    appendLine()
                    appendLine("defekt {")
                    appendLine("    buildUponDefaultConfig.set(true)")
                    if (promoteUnsafeCall) {
                        appendLine("    error(\"UnsafeCallOnNullableType\")")
                    }
                    if (useBaseline) {
                        appendLine("    baseline.set(layout.projectDirectory.file(\"config/defekt/baseline.xml\"))")
                    }
                    appendLine("}")
                },
                StandardCharsets.UTF_8,
            )
        }

        appDir.resolve("src/main/kotlin/sample/App.kt").apply {
            val _ = parent.createDirectories()
            writeText(
                """
                package sample

                fun compute(input: String?): Int {
                    val len = input!!.length
                    return len + 42
                }

                fun emptyFn() {}

                fun forbiddenGreeting(name: String): String = "hi ${'$'}name"
                """.trimIndent() + "\n",
                StandardCharsets.UTF_8,
            )
        }

        // 1. default compilation emits built-in and custom defektPlugins warnings directly in kotlinc
        writeAppBuild(promoteUnsafeCall = false, useBaseline = false)
        val defaultRun = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(":app:compileKotlin", "--stacktrace")
            .build()

        assertThat(defaultRun.task(":app:compileKotlin")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(defaultRun.output)
            .contains("[UnsafeCallOnNullableType]")
            .contains("[MagicNumber]")
            .contains("[EmptyFunctionBlock]")
            .contains("[ForbiddenGreeting]")

        // 2. promoting UnsafeCallOnNullableType to an error causes :app:compileKotlin to fail
        writeAppBuild(promoteUnsafeCall = true, useBaseline = false)
        val errorRun = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(":app:compileKotlin", "--rerun-tasks")
            .buildAndFail()

        assertThat(errorRun.task(":app:compileKotlin")?.outcome).isEqualTo(TaskOutcome.FAILED)
        assertThat(errorRun.output).contains("[UnsafeCallOnNullableType]")

        // 3. defektBaseline with -Pdefekt.ignoreFailures=true writes baseline.xml from compiler output
        val baselineRun = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(":app:defektBaseline", "-Pdefekt.ignoreFailures=true")
            .build()

        assertThat(baselineRun.task(":app:defektBaseline")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        val baselineFile = appDir.resolve("config/defekt/baseline.xml")
        assertThat(baselineFile).exists()
        val baselineXml = baselineFile.readText(StandardCharsets.UTF_8)
        assertThat(baselineXml)
            .contains("<SmellBaseline>")
            .contains("UnsafeCallOnNullableType:App.kt")
            .contains("MagicNumber:App.kt")
            .contains("EmptyFunctionBlock:App.kt")
            .contains("ForbiddenGreeting:App.kt")

        // 4. enabling baseline suppresses all baselined findings so :app:compileKotlin succeeds with 0 warnings
        writeAppBuild(promoteUnsafeCall = true, useBaseline = true)
        val baselinedRun = GradleRunner.create()
            .withProjectDir(projectDir.toFile())
            .withPluginClasspath()
            .withArguments(":app:compileKotlin", "--rerun-tasks")
            .build()

        assertThat(baselinedRun.task(":app:compileKotlin")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
        assertThat(baselinedRun.output)
            .doesNotContain("[UnsafeCallOnNullableType]")
            .doesNotContain("[MagicNumber]")
            .doesNotContain("[EmptyFunctionBlock]")
            .doesNotContain("[ForbiddenGreeting]")
    }

    private fun readResource(path: String): String =
        checkNotNull(javaClass.getResourceAsStream(path)) { "Missing test resource $path" }
            .bufferedReader(StandardCharsets.UTF_8)
            .use { it.readText() }
}
