package dev.defekt.core.baseline

import dev.defekt.core.findings.RecordedFinding
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile

/**
 * Generates or updates a `<SmellBaseline>` XML file from recorded findings while preserving manual suppressions.
 */
class BaselineUpdater(private val format: BaselineFormat = BaselineFormat()) {

    /**
     * Merges [findings] into an updated [DefaultBaseline], preserving any existing manually suppressed IDs.
     */
    fun merge(existing: DefaultBaseline?, findings: Collection<RecordedFinding>): DefaultBaseline {
        val manuallySuppressed = existing?.manuallySuppressedIssues.orEmpty()
        val currentIds = findings
            .mapTo(linkedSetOf()) { it.baselineId }
            .filterNot { it in manuallySuppressed }
            .sorted()
            .toCollection(linkedSetOf())
        return DefaultBaseline(
            manuallySuppressedIssues = manuallySuppressed.sorted().toCollection(linkedSetOf()),
            currentIssues = currentIds,
        )
    }

    /**
     * Reads an existing baseline at [targetPath] if present, merges [findings], and writes the updated XML.
     */
    fun update(targetPath: Path, findings: Collection<RecordedFinding>): DefaultBaseline {
        val existing = if (targetPath.exists() && targetPath.isRegularFile()) {
            format.read(targetPath)
        } else {
            null
        }
        val updated = merge(existing, findings)
        format.write(targetPath, updated)
        return updated
    }
}
