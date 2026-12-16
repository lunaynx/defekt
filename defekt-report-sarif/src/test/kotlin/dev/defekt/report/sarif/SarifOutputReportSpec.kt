package dev.defekt.report.sarif

import dev.defekt.api.RuleInstance
import dev.defekt.api.RuleSetId
import dev.defekt.api.Severity
import dev.defekt.api.testfixtures.createIssue
import dev.defekt.api.testfixtures.createIssueEntity
import dev.defekt.api.testfixtures.createIssueLocation
import dev.defekt.core.findings.RecordedFinding
import io.github.detekt.sarif4k.Level
import io.github.detekt.sarif4k.SarifSerializer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.URI

class SarifOutputReportSpec {

    @Test
    fun `renders non-baselined recorded findings as valid SARIF 2_1_0`() {
        val findings = listOf(
            RecordedFinding(
                baselineId = "MagicNumber:App.kt:App#run",
                ruleId = "MagicNumber",
                ruleSetId = "style",
                filePath = "src/main/kotlin/App.kt",
                fileName = "App.kt",
                signature = "App#run",
                message = "Avoid magic number 42",
                line = 10,
                column = 12,
                endLine = 10,
                endColumn = 14,
                startOffset = 100,
                endOffset = 102,
                severity = Severity.Error,
                baselined = false,
            ),
            RecordedFinding(
                baselineId = "UnusedImport:App.kt:App",
                ruleId = "UnusedImport",
                ruleSetId = "style",
                filePath = "src/main/kotlin/App.kt",
                fileName = "App.kt",
                signature = "App",
                message = "Baselined issue should be excluded",
                line = 2,
                column = 1,
                endLine = 2,
                endColumn = 20,
                startOffset = 10,
                endOffset = 29,
                severity = Severity.Warning,
                baselined = true,
            ),
        )
        val rules = listOf(
            RuleInstance(
                id = "MagicNumber",
                ruleSetId = RuleSetId("style"),
                url = URI("https://github.com/lunaynx/defekt"),
                description = "Reports magic numbers.",
                severity = Severity.Warning,
                active = true,
            )
        )

        val json = SarifOutputReport().renderFindings(findings, rules)
        val parsed = SarifSerializer.fromJson(json)
        val run = parsed.runs.single()

        assertThat(run.tool.driver.name).isEqualTo("defekt")
        assertThat(run.tool.driver.rules).hasSize(1)
        assertThat(run.results).hasSize(1)
        val result = run.results.orEmpty().single()
        assertThat(result.ruleID).isEqualTo("defekt.style.MagicNumber")
        assertThat(result.level).isEqualTo(Level.Error)
        assertThat(result.message.text).isEqualTo("Avoid magic number 42")
        assertThat(result.locations.orEmpty().single().physicalLocation?.artifactLocation?.uri)
            .isEqualTo("src/main/kotlin/App.kt")
    }

    @Test
    fun `renders issues excluding suppressed ones`() {
        val rule = RuleInstance(
            id = "SampleRule",
            ruleSetId = RuleSetId("bugs"),
            url = null,
            description = "Sample description.",
            severity = Severity.Warning,
            active = true,
        )
        val activeIssue = createIssue(
            ruleInstance = rule,
            entity = createIssueEntity(
                signature = "sig1",
                location = createIssueLocation(path = "Foo.kt", position = 1 to 1, endPosition = 1 to 5),
            ),
            severity = Severity.Warning,
        )
        val suppressedIssue = createIssue(
            ruleInstance = rule,
            entity = createIssueEntity(signature = "sig2"),
            suppressReasons = listOf("Suppressed"),
        )

        val json = SarifOutputReport().render(listOf(activeIssue, suppressedIssue), listOf(rule))
        val parsed = SarifSerializer.fromJson(json)

        assertThat(parsed.runs.single().results).hasSize(1)
        assertThat(parsed.runs.single().tool.driver.rules.orEmpty().single().help?.markdown).isNull()
    }
}
