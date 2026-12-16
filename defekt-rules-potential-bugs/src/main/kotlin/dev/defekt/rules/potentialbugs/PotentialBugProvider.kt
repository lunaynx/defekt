package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * The potential-bugs rule set provides rules that detect potential bugs.
 */
@ActiveByDefault(since = "1.0.0")
class PotentialBugProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("potential-bugs")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::AvoidReferentialEquality,
                ::Deprecation,
                ::ElseCaseInsteadOfExhaustiveWhen,
                ::EqualsAlwaysReturnsTrueOrFalse,
                ::EqualsWithHashCodeExist,
                ::EqualsWithHashCodeUseSameFields,
                ::ExitOutsideMain,
                ::ExplicitGarbageCollectionCall,
                ::HasPlatformType,
                ::ImplicitDefaultLocale,
                ::InvalidRange,
                ::LateinitUsage,
                ::MissingPackageDeclaration,
                ::NullCheckOnMutableProperty,
                ::UnconditionalJumpStatementInLoop,
                ::UnnamedParameterUse,
                ::UnnecessaryNotNullOperator,
                ::UnnecessaryNotNullCheck,
                ::UnnecessarySafeCall,
                ::UnreachableCode,
                ::UnsafeCallOnNullableType,
                ::UnsafeCast,
                ::UselessPostfixExpression,
                ::WrongEqualsTypeParameter,
                ::IgnoredReturnValue,
                ::ImplicitUnitReturnType,
                ::NullableToStringCall,
                ::UnreachableCatchBlock,
                ::CastToNullableType,
                ::CastNullableToNonNullableType,
                ::UnusedUnaryOperator,
                ::PropertyUsedBeforeDeclaration,
                ::MissingSuperCall,
                ::IgnoredJavaDefaultMethod,
            ),
        )
}
