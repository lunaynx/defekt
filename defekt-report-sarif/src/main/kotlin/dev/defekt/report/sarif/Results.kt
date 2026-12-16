package dev.defekt.report.sarif

import dev.defekt.api.Issue
import dev.defekt.api.Severity
import dev.defekt.api.suppressed
import dev.defekt.core.findings.RecordedFinding
import io.github.detekt.sarif4k.ArtifactLocation
import io.github.detekt.sarif4k.Level
import io.github.detekt.sarif4k.Message
import io.github.detekt.sarif4k.PhysicalLocation
import io.github.detekt.sarif4k.Region
import io.github.detekt.sarif4k.Result
import java.security.MessageDigest
import kotlin.io.path.invariantSeparatorsPathString
import io.github.detekt.sarif4k.Location as SarifLocation

internal fun toSarifResultsFromFindings(findings: List<RecordedFinding>): List<Result> =
    findings
        .filterNot { it.baselined }
        .map { it.toSarifResult() }

internal fun toSarifResultsFromIssues(issues: List<Issue>): List<Result> =
    issues
        .filterNot { it.suppressed }
        .map { it.toSarifResult() }

internal fun Severity.toResultLevel(): Level =
    when (this) {
        Severity.Error -> Level.Error
        Severity.Warning -> Level.Warning
        Severity.Info -> Level.Note
    }

private fun RecordedFinding.toSarifResult(): Result =
    Result(
        ruleID = "defekt.$ruleSetId.$ruleId",
        level = severity.toResultLevel(),
        locations = listOf(
            SarifLocation(
                physicalLocation = PhysicalLocation(
                    region = Region(
                        startLine = line.toLong(),
                        startColumn = column.toLong(),
                        endLine = endLine.toLong(),
                        endColumn = endColumn.toLong(),
                    ),
                    artifactLocation = ArtifactLocation(
                        uri = filePath.replace('\\', '/'),
                        uriBaseID = SRCROOT,
                    ),
                )
            )
        ),
        message = Message(text = message),
        partialFingerprints = mapOf(
            "signature/v1" to signature.sha1(),
        ),
    )

private fun Issue.toSarifResult(): Result =
    Result(
        ruleID = "defekt.${ruleInstance.ruleSetId}.${ruleInstance.id}",
        level = if (severity != ruleInstance.severity) severity.toResultLevel() else null,
        locations = (listOf(location) + references.map { it.location }).map { it.toSarifLocation() }.distinct(),
        message = Message(text = message),
        partialFingerprints = mapOf(
            "signature/v1" to entity.signature.sha1(),
        ),
    )

private fun Issue.Location.toSarifLocation(): SarifLocation =
    SarifLocation(
        physicalLocation = PhysicalLocation(
            region = Region(
                startLine = source.line.toLong(),
                startColumn = source.column.toLong(),
                endLine = endSource.line.toLong(),
                endColumn = endSource.column.toLong(),
            ),
            artifactLocation = ArtifactLocation(
                uri = path.invariantSeparatorsPathString,
                uriBaseID = SRCROOT,
            ),
        )
    )

private fun String.sha1(): String =
    MessageDigest
        .getInstance("SHA-1")
        .digest(toByteArray())
        .joinToString("") { it.toUByte().toString(radix = 16).padStart(2, '0') }
