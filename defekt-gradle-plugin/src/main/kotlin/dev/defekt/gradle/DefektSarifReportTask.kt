package dev.defekt.gradle

import dev.defekt.gradle.internal.FindingsReader
import dev.defekt.gradle.internal.RecordedFinding
import io.github.detekt.sarif4k.ArtifactLocation
import io.github.detekt.sarif4k.Level
import io.github.detekt.sarif4k.Location
import io.github.detekt.sarif4k.Message
import io.github.detekt.sarif4k.PhysicalLocation
import io.github.detekt.sarif4k.Region
import io.github.detekt.sarif4k.Result
import io.github.detekt.sarif4k.Run
import io.github.detekt.sarif4k.SarifSchema210
import io.github.detekt.sarif4k.SarifSerializer
import io.github.detekt.sarif4k.Tool
import io.github.detekt.sarif4k.ToolComponent
import io.github.detekt.sarif4k.Version
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText

/**
 * Reads recorded compiler plugin findings and renders a SARIF 2.1.0 JSON report.
 */
@CacheableTask
abstract class DefektSarifReportTask : DefaultTask() {

    /**
     * Per-compilation findings directories populated by the defekt compiler plugin.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val findingsDirs: ConfigurableFileCollection

    /**
     * Target SARIF 2.1.0 report file.
     */
    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    /**
     * Aggregates non-baselined findings from [findingsDirs] and writes SARIF 2.1.0 JSON to [outputFile].
     */
    @TaskAction
    fun generateReport() {
        val findings = FindingsReader.readAll(findingsDirs.files.map { it.toPath() })
            .filterNot { it.baselined }

        val schema = SarifSchema210(
            schema = SARIF_SCHEMA_URL,
            version = Version.The210,
            runs = listOf(
                Run(
                    tool = Tool(
                        driver = ToolComponent(
                            guid = TOOL_GUID,
                            informationURI = "https://github.com/lunaynx/defekt",
                            language = "en",
                            name = "defekt",
                            organization = "defekt",
                        )
                    ),
                    results = findings.map { it.toSarifResult() },
                )
            ),
        )

        val targetPath = outputFile.get().asFile.toPath()
        val _ = targetPath.createParentDirectories()
        targetPath.writeText(SarifSerializer.toJson(schema), StandardCharsets.UTF_8)
        logger.lifecycle("Wrote defekt SARIF report to {} ({} findings).", targetPath, findings.size)
    }

    private fun RecordedFinding.toSarifResult(): Result =
        Result(
            ruleID = "defekt.$ruleSetId.$ruleId",
            level = severity.toSarifLevel(),
            locations = listOf(
                Location(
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

    private fun String.toSarifLevel(): Level =
        when (lowercase()) {
            "error" -> Level.Error
            "info" -> Level.Note
            else -> Level.Warning
        }

    private fun String.sha1(): String =
        MessageDigest
            .getInstance("SHA-1")
            .digest(toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { it.toUByte().toString(radix = 16).padStart(2, '0') }

    companion object {
        private const val SARIF_SCHEMA_URL =
            "https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json"
        private const val TOOL_GUID = "6a15e9d4-9a4e-4b92-b03a-7383f965d4f1"
        private const val SRCROOT = "%SRCROOT%"
    }
}
