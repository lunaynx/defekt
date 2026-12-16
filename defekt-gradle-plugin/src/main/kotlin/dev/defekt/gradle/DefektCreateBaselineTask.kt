package dev.defekt.gradle

import dev.defekt.gradle.internal.BaselineXml
import dev.defekt.gradle.internal.FindingsReader
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Generates or updates a `<SmellBaseline>` XML baseline file by reading findings emitted by the
 * defekt Kotlin compiler plugin without re-running static analysis.
 */
@DisableCachingByDefault(because = "Updates an existing baseline file in place while preserving manual suppressions.")
abstract class DefektCreateBaselineTask : DefaultTask() {

    /**
     * Per-compilation findings directories populated by the defekt compiler plugin.
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val findingsDirs: ConfigurableFileCollection

    /**
     * Target XML baseline file to create or update.
     */
    @get:OutputFile
    abstract val baselineFile: RegularFileProperty

    /**
     * Aggregates recorded compiler findings and writes the updated `<SmellBaseline>` XML file.
     */
    @TaskAction
    fun createBaseline() {
        val targetPath = baselineFile.get().asFile.toPath()
        val findings = FindingsReader.readAll(findingsDirs.files.map { it.toPath() })
        val updated = BaselineXml.update(targetPath, findings)
        logger.lifecycle(
            "Updated defekt baseline at {} ({} current issues, {} manually suppressed).",
            targetPath,
            updated.currentIssues.size,
            updated.manuallySuppressedIssues.size,
        )
    }
}
