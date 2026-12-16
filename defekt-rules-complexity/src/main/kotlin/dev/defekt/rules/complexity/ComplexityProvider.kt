package dev.defekt.rules.complexity

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * This rule set contains rules that report complex code.
 */
@ActiveByDefault(since = "1.0.0")
class ComplexityProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("complexity")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::LongParameterList,
                ::LongMethod,
                ::LargeClass,
                ::ComplexInterface,
                ::CyclomaticComplexMethod,
                ::CognitiveComplexMethod,
                ::StringLiteralDuplication,
                ::MethodOverloading,
                ::NestedBlockDepth,
                ::TooManyFunctions,
                ::ComplexCondition,
                ::LabeledExpression,
                ::NamedArguments,
            ),
        )
}
