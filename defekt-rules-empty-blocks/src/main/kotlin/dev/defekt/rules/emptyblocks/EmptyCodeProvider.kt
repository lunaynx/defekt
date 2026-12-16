package dev.defekt.rules.emptyblocks

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * The empty-blocks ruleset contains rules that will report empty blocks of code
 * which should be avoided.
 */
@ActiveByDefault(since = "1.0.0")
class EmptyCodeProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("empty-blocks")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::EmptyCatchBlock,
                ::EmptyClassBlock,
                ::EmptyDefaultConstructor,
                ::EmptyDoWhileBlock,
                ::EmptyElseBlock,
                ::EmptyFinallyBlock,
                ::EmptyForBlock,
                ::EmptyFunctionBlock,
                ::EmptyIfBlock,
                ::EmptyInitBlock,
                ::EmptyKotlinFile,
                ::EmptySecondaryConstructor,
                ::EmptyTryBlock,
                ::EmptyWhenBlock,
                ::EmptyWhileBlock,
            )
        )
}
