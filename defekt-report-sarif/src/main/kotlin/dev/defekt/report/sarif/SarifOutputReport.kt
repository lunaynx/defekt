package dev.defekt.report.sarif

import dev.defekt.api.Issue
import dev.defekt.api.OutputReport
import dev.defekt.api.RuleInstance
import dev.defekt.core.findings.RecordedFinding
import io.github.detekt.sarif4k.Result
import io.github.detekt.sarif4k.Run
import io.github.detekt.sarif4k.SarifSchema210
import io.github.detekt.sarif4k.SarifSerializer
import io.github.detekt.sarif4k.Tool
import io.github.detekt.sarif4k.ToolComponent
import io.github.detekt.sarif4k.Version

/**
 * SARIF artifact URI base placeholder representing the project source root.
 */
const val SRCROOT: String = "%SRCROOT%"

/**
 * Renders defekt analysis results into SARIF 2.1.0 JSON format.
 */
class SarifOutputReport : OutputReport() {

    override val id: String = "sarif"

    override fun render(issues: List<Issue>, rules: List<RuleInstance>): String =
        renderSchema(toSarifResultsFromIssues(issues), rules)

    /**
     * Renders [findings] collected by the compiler plugin into a SARIF 2.1.0 JSON report.
     */
    fun renderFindings(findings: List<RecordedFinding>, rules: List<RuleInstance> = emptyList()): String =
        renderSchema(toSarifResultsFromFindings(findings), rules)

    private fun renderSchema(results: List<Result>, rules: List<RuleInstance>): String {
        val sarifSchema210 = SarifSchema210(
            schema = "https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json",
            version = Version.The210,
            runs = listOf(
                Run(
                    tool = Tool(
                        driver = ToolComponent(
                            guid = "6a15e9d4-9a4e-4b92-b03a-7383f965d4f1",
                            informationURI = "https://github.com/lunaynx/defekt",
                            language = "en",
                            name = "defekt",
                            rules = rules.map { it.toDescriptor() },
                            organization = "defekt",
                        )
                    ),
                    results = results,
                )
            ),
        )
        return SarifSerializer.toJson(sarifSchema210)
    }
}
