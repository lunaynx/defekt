package dev.defekt.rules.performance

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * The performance rule set analyzes code for potential performance problems.
 */
@ActiveByDefault(since = "1.0.0")
class PerformanceProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("performance")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::SpreadOperator,
                ::UnnecessarySubjectlessWhen,
                ::UnnecessaryInitOnArray,
                ::UnnecessaryTemporaryInstantiation,
                ::UnnecessaryTypeCasting,
                ::UnnecessaryPartOfBinaryExpression,
            ),
        )
}
