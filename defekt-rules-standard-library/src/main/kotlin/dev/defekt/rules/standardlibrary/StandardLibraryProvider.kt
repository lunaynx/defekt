package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * The Standard Library (stdlib) ruleset provides rules that assert the correct usage of the classes in the stdlib.
 */
@ActiveByDefault(since = "2.0.0")
class StandardLibraryProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("standard-library")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::AlsoCouldBeApply,
                ::ArrayPrimitive,
                ::CharArrayToStringCall,
                ::CouldBeSequence,
                ::DontDowncastCollectionTypes,
                ::DoubleMutabilityForCollection,
                ::ForEachOnRange,
                ::IteratorHasNextCallsNextMethod,
                ::IteratorNotThrowingNoSuchElementException,
                ::MapGetWithNotNullAssertionOperator,
                ::MissingUseCall,
                ::MultilineRawStringIndentation,
                ::NestedScopeFunctions,
                ::RedundantHigherOrderMapUsage,
                ::ReplaceSafeCallChainWithRun,
                ::TrimMultilineRawString,
                ::UnnecessaryAny,
                ::UnnecessaryApply,
                ::UnnecessaryFilter,
                ::UnnecessaryLet,
                ::UnnecessaryReversed,
                ::UseAnyOrNoneInsteadOfFind,
                ::UseCheckNotNull,
                ::UseCheckOrError,
                ::UseEmptyCounterpart,
                ::UseIfEmptyOrIfBlank,
                ::UseIsNullOrEmpty,
                ::UselessCallOnNotNull,
                ::UseLet,
                ::UseOrEmpty,
                ::UseRequire,
                ::UseRequireNotNull,
                ::UseSumOfInsteadOfFlatMapSize,
            )
        )
}
