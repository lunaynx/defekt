package dev.defekt.api

import dev.defekt.api.internal.validateIdentifier
import dev.drewhamilton.poko.Poko

/**
 * A named collection of rule factories provided by a [RuleSetProvider].
 */
class RuleSet(val id: RuleSetId, val rules: Map<RuleName, (Config) -> Rule>) {
    companion object {
        /**
         * Builds a [RuleSet] by indexing [rules] using each rule's default [Rule.ruleName].
         */
        operator fun invoke(id: RuleSetId, rules: List<(Config) -> Rule>): RuleSet =
            RuleSet(id, rules.associateBy { it(Config.empty).ruleName })
    }
}

/**
 * Validated identifier for a [RuleSet].
 */
@Poko
class RuleSetId(val value: String) {
    init {
        validateIdentifier(value)
    }

    override fun toString(): String = value
}
