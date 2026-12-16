package dev.defekt.gradle

import dev.defekt.gradle.report.ReportMergeTask
import io.github.detekt.sarif4k.Level
import io.github.detekt.sarif4k.SarifSerializer
import org.assertj.core.api.Assertions.assertThat
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

class DefektTasksSpec {

    @Test
    fun `DefektCreateBaselineTask aggregates findings JSON and preserves ManuallySuppressedIssues`(
        @TempDir tempDir: Path,
    ) {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.toFile()).build()
        val mainFindingsDir = tempDir.resolve("build/defekt/jvm/main/findings").createDirectories()
        val testFindingsDir = tempDir.resolve("build/defekt/jvm/test/findings").createDirectories()

        mainFindingsDir.resolve("a1b2c3.json").writeText(
            """
            [
              {"baselineId":"MagicNumber:Foo.kt${'$'}Foo.bar","ruleId":"MagicNumber","ruleSetId":"style","filePath":"src/main/kotlin/Foo.kt","fileName":"Foo.kt","signature":"Foo.bar","message":"Magic number 42","line":10,"column":5,"endLine":10,"endColumn":7,"startOffset":100,"endOffset":102,"severity":"Warning","baselined":false},
              {"baselineId":"ManualRule:Foo.kt${'$'}Foo.manual","ruleId":"ManualRule","ruleSetId":"style","filePath":"src/main/kotlin/Foo.kt","fileName":"Foo.kt","signature":"Foo.manual","message":"Manually suppressed","line":12,"column":1,"endLine":12,"endColumn":5,"startOffset":120,"endOffset":124,"severity":"Warning","baselined":true}
            ]
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )
        testFindingsDir.resolve("Sample.findings.json").writeText(
            """
            [
              {"baselineId":"EmptyFunctionBlock:BarTest.kt${'$'}BarTest.empty","ruleId":"EmptyFunctionBlock","ruleSetId":"empty-blocks","filePath":"src/test/kotlin/BarTest.kt","fileName":"BarTest.kt","signature":"BarTest.empty","message":"Empty function block","line":4,"column":1,"endLine":4,"endColumn":15,"startOffset":40,"endOffset":54,"severity":"Error","baselined":false}
            ]
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )

        val baselinePath = tempDir.resolve("config/defekt/baseline.xml")
        val _ = baselinePath.parent.createDirectories()
        baselinePath.writeText(
            """
            <?xml version="1.0" ?>
            <SmellBaseline>
              <ManuallySuppressedIssues>
                <ID>ManualRule:Foo.kt${'$'}Foo.manual</ID>
              </ManuallySuppressedIssues>
              <CurrentIssues>
                <ID>StaleIssue:Old.kt${'$'}Old.gone</ID>
              </CurrentIssues>
            </SmellBaseline>
            """.trimIndent() + "\n",
            StandardCharsets.UTF_8,
        )

        val task = project.tasks.register("defektBaseline", DefektCreateBaselineTask::class.java) {
            it.findingsDirs.from(mainFindingsDir.toFile(), testFindingsDir.toFile())
            it.baselineFile.set(baselinePath.toFile())
        }.get()

        task.createBaseline()

        val xml = baselinePath.readText(StandardCharsets.UTF_8)
        assertThat(xml).isEqualTo(
            """
            <?xml version="1.0" ?>
            <SmellBaseline>
              <ManuallySuppressedIssues>
                <ID>ManualRule:Foo.kt${'$'}Foo.manual</ID>
              </ManuallySuppressedIssues>
              <CurrentIssues>
                <ID>EmptyFunctionBlock:BarTest.kt${'$'}BarTest.empty</ID>
                <ID>MagicNumber:Foo.kt${'$'}Foo.bar</ID>
              </CurrentIssues>
            </SmellBaseline>
            """.trimIndent() + "\n"
        )
    }

    @Test
    fun `DefektGenerateConfigTask writes default YAML configuration`(@TempDir tempDir: Path) {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.toFile()).build()
        val configPath = tempDir.resolve("config/defekt/defekt.yml")

        val task = project.tasks.register("defektGenerateConfig", DefektGenerateConfigTask::class.java) {
            it.configFile.set(configPath.toFile())
        }.get()

        task.generateConfig()

        val content = configPath.readText(StandardCharsets.UTF_8)
        assertThat(content)
            .contains("config:")
            .contains("validation: true")
            .contains("warningsAsErrors: false")
    }

    @Test
    fun `DefektSarifReportTask renders non-baselined findings as SARIF 2_1_0`(@TempDir tempDir: Path) {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.toFile()).build()
        val findingsDir = tempDir.resolve("build/defekt/jvm/main/findings").createDirectories()
        findingsDir.resolve("entry.json").writeText(
            """
            [
              {"baselineId":"MagicNumber:Foo.kt${'$'}Foo.bar","ruleId":"MagicNumber","ruleSetId":"style","filePath":"src/main/kotlin/Foo.kt","fileName":"Foo.kt","signature":"Foo.bar","message":"Magic number 42","line":10,"column":5,"endLine":10,"endColumn":7,"startOffset":100,"endOffset":102,"severity":"Error","baselined":false},
              {"baselineId":"SuppressedRule:Foo.kt${'$'}Foo.old","ruleId":"SuppressedRule","ruleSetId":"style","filePath":"src/main/kotlin/Foo.kt","fileName":"Foo.kt","signature":"Foo.old","message":"Baselined","line":2,"column":1,"endLine":2,"endColumn":5,"startOffset":10,"endOffset":14,"severity":"Warning","baselined":true}
            ]
            """.trimIndent(),
            StandardCharsets.UTF_8,
        )

        val sarifPath = tempDir.resolve("build/reports/defekt/defekt.sarif")
        val task = project.tasks.register("defektSarifReport", DefektSarifReportTask::class.java) {
            it.findingsDirs.from(findingsDir.toFile())
            it.outputFile.set(sarifPath.toFile())
        }.get()

        task.generateReport()

        val parsed = SarifSerializer.fromJson(sarifPath.readText(StandardCharsets.UTF_8))
        val results = parsed.runs.single().results.orEmpty()
        assertThat(results).hasSize(1)
        val result = results.single()
        assertThat(result.ruleID).isEqualTo("defekt.style.MagicNumber")
        assertThat(result.level).isEqualTo(Level.Error)
        assertThat(result.message.text).isEqualTo("Magic number 42")
        assertThat(result.locations?.single()?.physicalLocation?.artifactLocation?.uri)
            .isEqualTo("src/main/kotlin/Foo.kt")
        assertThat(result.partialFingerprints).containsKey("signature/v1")
    }

    @Test
    fun `ReportMergeTask merges multiple SARIF reports`(@TempDir tempDir: Path) {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.toFile()).build()
        val input1 = tempDir.resolve("input_1.sarif.json")
        val input2 = tempDir.resolve("input_2.sarif.json")
        input1.writeText(readResource("/input_1.sarif.json"), StandardCharsets.UTF_8)
        input2.writeText(readResource("/input_2.sarif.json"), StandardCharsets.UTF_8)

        val outputPath = tempDir.resolve("build/reports/merged.sarif")
        val task = project.tasks.register("reportMerge", ReportMergeTask::class.java) {
            it.input.from(input1.toFile(), input2.toFile())
            it.output.set(outputPath.toFile())
        }.get()

        task.merge()

        val merged = SarifSerializer.fromJson(outputPath.readText(StandardCharsets.UTF_8))
        assertThat(merged.runs.single().results).hasSize(6)
    }

    private fun readResource(path: String): String =
        checkNotNull(javaClass.getResourceAsStream(path)) { "Missing test resource $path" }
            .bufferedReader(StandardCharsets.UTF_8)
            .use { it.readText() }
}
