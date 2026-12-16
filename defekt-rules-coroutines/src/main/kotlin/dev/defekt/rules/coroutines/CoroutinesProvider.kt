package dev.defekt.rules.coroutines

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * The coroutines rule set analyzes code for potential coroutines problems.
 */
@ActiveByDefault(since = "1.4.0")
class CoroutinesProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("coroutines")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::CoroutineLaunchedInTestWithoutRunTest,
                ::GlobalCoroutineUsage,
                ::InjectDispatcher,
                ::MissingStackTraceRecoverable,
                ::RedundantSuspendModifier,
                ::SleepInsteadOfDelay,
                ::SuspendFunWithFlowReturnType,
                ::SuspendFunWithCoroutineScopeReceiver,
                ::SuspendFunSwallowedCancellation,
                ::SuspendFunInFinallySection,
            ),
        )
}
