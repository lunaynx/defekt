package dev.defekt.core.baseline

import dev.defekt.api.Issue
import dev.defekt.core.findings.RecordedFinding
import kotlin.io.path.name

/**
 * Builds canonical baseline finding IDs in the format `ruleId:fileName:signature`.
 */
object BaselineId {

    /**
     * Formats a canonical baseline ID from [ruleId], [fileName], and [signature].
     */
    fun of(ruleId: String, fileName: String, signature: String): String = "$ruleId:$fileName:$signature"

    /**
     * Computes the canonical baseline ID for an [Issue].
     */
    fun of(issue: Issue): String = of(issue.ruleInstance.id, issue.location.path.name, issue.entity.signature)

    /**
     * Computes the canonical baseline ID for a [RecordedFinding].
     */
    fun of(finding: RecordedFinding): String = of(finding.ruleId, finding.fileName, finding.signature)
}
