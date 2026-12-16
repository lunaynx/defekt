package dev.defekt.api

import dev.drewhamilton.poko.Poko
import java.net.URI
import java.nio.file.Path

/**
 * Represents a resolved analysis issue combining a [RuleInstance] with its reported location and severity.
 */
@Poko
class Issue(
    val ruleInstance: RuleInstance,
    val entity: Entity,
    val references: List<Entity>,
    val message: String,
    val severity: Severity,
    val suppressReasons: List<String> = emptyList(),
) {

    /**
     * Primary location of this issue.
     */
    val location: Location
        get() = entity.location

    /**
     * Lightweight entity metadata decoupled from compiler AST nodes.
     */
    @Poko
    class Entity(val signature: String, val location: Location)

    /**
     * Lightweight location metadata for reporting.
     */
    @Poko
    class Location(
        val source: SourceLocation,
        val endSource: SourceLocation,
        val text: TextLocation,
        val path: Path,
    ) : Comparable<Location> {
        override fun compareTo(other: Location): Int = compareValuesBy(this, other, { it.path }, { it.source })
    }
}

/**
 * Returns `true` when this issue has one or more suppression reasons.
 */
val Issue.suppressed: Boolean
    get() = suppressReasons.isNotEmpty()

/**
 * Describes an instantiated rule along with its rule set, documentation, configured severity, and activation state.
 */
@Poko
class RuleInstance(
    val id: String,
    val ruleSetId: RuleSetId,
    val url: URI?,
    val description: String,
    val severity: Severity,
    val active: Boolean,
)
