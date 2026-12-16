package dev.defekt.generator.collection

/**
 * Combines a collected [RuleSetProvider] with its sorted [Rule] definitions.
 */
data class RuleSetPage(val ruleSet: RuleSetProvider, val rules: List<Rule>)
