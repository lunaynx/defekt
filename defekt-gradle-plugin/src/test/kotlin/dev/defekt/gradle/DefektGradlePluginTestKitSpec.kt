package dev.defekt.gradle

import io.github.detekt.sarif4k.SarifSerializer
import org.assertj.core.api.Assertions.assertThat
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.io.path.createDirectories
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

    private fun readResource(path: String): String =
        checkNotNull(javaClass.getResourceAsStream(path)) { "Missing test resource $path" }
            .bufferedReader(StandardCharsets.UTF_8)
            .use { it.readText() }
}
