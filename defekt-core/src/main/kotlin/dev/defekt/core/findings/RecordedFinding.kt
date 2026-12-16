package dev.defekt.core.findings

import dev.defekt.api.Severity

/**
 * Serializable representation of a finding emitted during Kotlin compilation for downstream baseline and report tasks.
 */
data class RecordedFinding(
    val baselineId: String,
    val ruleId: String,
    val ruleSetId: String,
    val filePath: String,
    val fileName: String,
    val signature: String,
    val message: String,
    val line: Int,
    val column: Int,
    val endLine: Int,
    val endColumn: Int,
    val startOffset: Int,
    val endOffset: Int,
    val severity: Severity,
    val baselined: Boolean,
)
