package dev.defekt.api

/**
 * ServiceLoader entry point for contributing a [RuleSet] to defekt.
 */
interface RuleSetProvider {

    /**
     * Unique identifier of the rule set supplied by this provider.
     */
    val ruleSetId: RuleSetId

    /**
     * Creates and returns the [RuleSet] instance.
     */
    fun instance(): RuleSet
}
