package dev.defekt.api

/**
 * Evaluates whether a reported [Finding] should be suppressed in the given [DefektFileContext].
 */
fun interface Suppressor {

    /**
     * Returns `true` when [finding] should be suppressed.
     */
    fun shouldSuppress(finding: Finding, context: DefektFileContext): Boolean
}
