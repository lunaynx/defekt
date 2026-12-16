package dev.defekt.rules.ruleauthors

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider

/**
 * The rule authors ruleset provides rules that ensure good practices when writing defekt rules.
 *
 * **Note: The `ruleauthors` rule set is not included in the default built-in rule set.**
 *
 * To enable this rule set, add `defektPlugins("dev.defekt:defekt-rules-ruleauthors:$version")`
 * to your Gradle `dependencies`.
 */
@ActiveByDefault("1.22.0")
class RuleAuthorsProvider : RuleSetProvider {

    override val ruleSetId = RuleSetId("ruleauthors")

    override fun instance() =
        RuleSet(
            ruleSetId,
            listOf(
                ::LeakingSessionBoundType,
                ::UseEntityAtName,
            ),
        )
}
