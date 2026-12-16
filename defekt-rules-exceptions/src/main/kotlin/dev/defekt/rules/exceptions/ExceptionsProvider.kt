package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * Rules in this rule set report issues related to how code throws and handles Exceptions.
 */
@ActiveByDefault(since = "1.0.0")
class ExceptionsProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("exceptions")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::TooGenericExceptionCaught,
                ::ExceptionRaisedInUnexpectedLocation,
                ::TooGenericExceptionThrown,
                ::NotImplementedDeclaration,
                ::PrintStackTrace,
                ::InstanceOfCheckForException,
                ::ThrowingExceptionsWithoutMessageOrCause,
                ::ReturnFromFinally,
                ::ThrowingExceptionFromFinally,
                ::ThrowingExceptionInMain,
                ::RethrowCaughtException,
                ::ThrowingNewInstanceOfSameException,
                ::SwallowedException,
                ::ObjectExtendsThrowable,
                ::ErrorUsageWithThrowable,
            ),
        )
}
