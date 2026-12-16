package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider
import dev.defekt.rules.style.movelambdaout.UnnecessaryBracesAroundTrailingLambda
import dev.defekt.rules.style.optional.MandatoryBracesLoops
import dev.defekt.rules.style.optional.OptionalUnit

/**
 * The Style ruleset provides rules that assert the style of the code.
 * This will help keep code in line with the given
 * code style guidelines.
 */
@ActiveByDefault(since = "1.0.0")
class StyleGuideProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("style")

    // rule registration list intentionally enumerates all rules in the rule set
    @Suppress("LongMethod")
    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::AbstractClassCanBeConcreteClass,
                ::AbstractClassCanBeInterface,
                ::AvoidDollarLiteralInterpolation,
                ::BracesOnIfStatements,
                ::BracesOnWhenStatements,
                ::CanBeNonNullable,
                ::CascadingCallWrapping,
                ::ClassOrdering,
                ::CollapseAnnotationUseSiteTargets,
                ::CollapsibleIfStatements,
                ::DataClassContainsFunctions,
                ::DataClassShouldBeImmutable,
                ::DestructuringDeclarationWithTooManyEntries,
                ::DoubleNegativeExpression,
                ::DoubleNegativeLambda,
                ::EqualsNullCall,
                ::EqualsOnSignatureLine,
                ::ExplicitCollectionElementAccessMethod,
                ::ExplicitItLambdaMultipleParameters,
                ::ExplicitItLambdaParameter,
                ::ExpressionBodySyntax,
                ::ForbiddenAnnotation,
                ::ForbiddenComment,
                ::ForbiddenImport,
                ::ForbiddenMethodCall,
                ::ForbiddenNamedParam,
                ::ForbiddenOptIn,
                ::ForbiddenSuperclass,
                ::ForbiddenSuppress,
                ::ForbiddenVoid,
                ::FunctionOnlyReturningConstant,
                ::LoopWithTooManyJumpStatements,
                ::MagicNumber,
                ::MandatoryBracesLoops,
                ::MaxChainedCallsOnSameLine,
                ::MaxLineLength,
                ::MayBeConstant,
                ::ModifierOrder,
                ::MultilineLambdaItParameter,
                ::NestedClassesVisibility,
                ::NewLineAtEndOfFile,
                ::NoTabs,
                ::NullableBooleanCheck,
                ::ObjectLiteralToLambda,
                ::OneTopLevelClassOrObjectPerFile,
                ::OptionalAbstractKeyword,
                ::OptionalUnit,
                ::ProtectedMemberInFinalClass,
                ::RangeUntilInsteadOfRangeTo,
                ::RedundantConstructorKeyword,
                ::RedundantExplicitOperatorCall,
                ::RedundantExplicitType,
                ::RedundantVisibilityModifier,
                ::ReturnCount,
                ::SafeCast,
                ::SerialVersionUIDInSerializableClass,
                ::SpacingAfterPackageAndImports,
                ::StringShouldBeRawString,
                ::ThrowsCount,
                ::TrailingWhitespace,
                ::UnderscoresInNumericLiterals,
                ::UnnecessaryBackticks,
                ::UnnecessaryBracesAroundTrailingLambda,
                ::UnnecessaryChainedSafeCall,
                ::UnnecessaryCompanionObjectAccess,
                ::UnnecessaryFullyQualifiedName,
                ::UnnecessaryInheritance,
                ::UnnecessaryInnerClass,
                ::UnnecessaryParentheses,
                ::UnusedImport,
                ::UnusedParameter,
                ::UnusedPrivateClass,
                ::UnusedPrivateFunction,
                ::UnusedPrivateProperty,
                ::UnusedVariable,
                ::UseArrayLiteralsInAnnotations,
                ::UseDataClass,
                ::UseIfInsteadOfWhen,
                ::UtilityClassWithPublicConstructor,
                ::VarCouldBeVal,
                ::WildcardImport,
            ),
        )
}
