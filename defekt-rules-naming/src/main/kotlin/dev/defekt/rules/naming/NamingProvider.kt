package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * The naming ruleset contains rules which assert the naming of different parts of the codebase.
 */
@ActiveByDefault(since = "1.0.0")
class NamingProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("naming")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::MatchingDeclarationName,
                ::MemberNameEqualsClassName,
                ::InvalidPackageDeclaration,
                ::NoNameShadowing,
                ::TopLevelPropertyNaming,
                ::BooleanPropertyNaming,
                ::LambdaParameterNaming,
                ::ConstructorParameterNaming,
                ::ForbiddenClassName,
                ::ClassNaming,
                ::PackageNaming,
                ::EnumNaming,
                ::ObjectPropertyNaming,
                ::FunctionParameterNaming,
                ::FunctionNaming,
                ::FunctionNameMinLength,
                ::FunctionNameMaxLength,
                ::VariableMaxLength,
                ::VariableMinLength,
                ::VariableNaming,
                ::NonBooleanPropertyPrefixedWithIs,
            ),
        )
}
