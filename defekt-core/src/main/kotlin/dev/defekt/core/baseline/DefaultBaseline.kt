package dev.defekt.core.baseline

import dev.defekt.api.Baseline
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile

/**
 * Default immutable [Baseline] implementation backed by sets of finding IDs.
 */
data class DefaultBaseline(
    override val manuallySuppressedIssues: Set<String>,
    override val currentIssues: Set<String>,
) : Baseline {

    override fun contains(id: String): Boolean =
        currentIssues.contains(id) || manuallySuppressedIssues.contains(id)

    companion object {

        /**
         * Loads a [Baseline] from an existing XML file at [baselineFile].
         */
        fun load(baselineFile: Path): DefaultBaseline {
            require(baselineFile.exists()) { "Baseline file does not exist: $baselineFile" }
            require(baselineFile.isRegularFile()) { "Baseline file is not a regular file: $baselineFile" }
            return BaselineFormat().read(baselineFile)
        }
    }
}

internal const val SMELL_BASELINE = "SmellBaseline"
internal const val MANUALLY_SUPPRESSED_ISSUES = "ManuallySuppressedIssues"
internal const val CURRENT_ISSUES = "CurrentIssues"
internal const val ID = "ID"
