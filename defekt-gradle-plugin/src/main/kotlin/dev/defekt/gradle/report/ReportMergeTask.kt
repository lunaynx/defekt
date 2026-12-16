package dev.defekt.gradle.report

import io.github.detekt.sarif4k.SarifSerializer
import io.github.detekt.sarif4k.merge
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
import kotlin.io.path.createParentDirectories
import kotlin.io.path.writeText

/**
 * Merges multiple SARIF 2.1.0 reports across subprojects into a single SARIF report.
 */
@CacheableTask
abstract class ReportMergeTask : DefaultTask() {

    /**
     * Input SARIF report files (`*.sarif` or `*.sarif.json`) to merge.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val input: ConfigurableFileCollection

    /**
     * Destination file for the merged SARIF 2.1.0 output.
     */
    @get:OutputFile
    abstract val output: RegularFileProperty

    /**
     * Merges all existing SARIF input files and writes the combined report to [output].
     */
    @TaskAction
    fun merge() {
        val sarifs = input.files
            .filter { it.exists() && (it.extension == "sarif" || it.name.endsWith(".sarif.json")) }
            .sortedBy { it.absolutePath }

        if (sarifs.isEmpty()) {
            logger.info("No SARIF input files found to merge.")
            return
        }

        val merged = sarifs
            .map { SarifSerializer.fromJson(it.readText(StandardCharsets.UTF_8)) }
            .reduce { acc, next -> acc.merge(next) }

        val targetPath = output.get().asFile.toPath()
        val _ = targetPath.createParentDirectories()
        targetPath.writeText(SarifSerializer.toJson(merged), StandardCharsets.UTF_8)
        logger.lifecycle("Merged {} SARIF reports into {}.", sarifs.size, targetPath)
    }
}
