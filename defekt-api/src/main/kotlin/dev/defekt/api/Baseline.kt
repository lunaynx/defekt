package dev.defekt.api

/**
 * Represents a baseline of previously accepted or manually suppressed findings.
 */
interface Baseline {

    /**
     * Finding IDs explicitly suppressed by developers and preserved across baseline updates.
     */
    val manuallySuppressedIssues: Set<String>

    /**
     * Finding IDs recorded during baseline generation.
     */
    val currentIssues: Set<String>

    /**
     * Returns `true` if [id] is listed in either [manuallySuppressedIssues] or [currentIssues].
     */
    fun contains(id: String): Boolean
}
