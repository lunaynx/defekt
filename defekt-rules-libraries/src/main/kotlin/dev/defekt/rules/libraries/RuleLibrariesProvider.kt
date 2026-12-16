package dev.defekt.rules.libraries

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.RuleSetProvider

/**
 * Rules in this rule set report issues related to libraries API exposure.
 *
 * **Note: The `libraries` rule set is not included in the default built-in rule set.**
 *
 * To enable this rule set, add `defektPlugins("dev.defekt:defekt-rules-libraries:$version")`
 * to your Gradle `dependencies`.
 */
@ActiveByDefault("1.16.0")
class RuleLibrariesProvider : RuleSetProvider {

    override val ruleSetId = RuleSetId("libraries")

    override fun instance() =
        RuleSet(
            ruleSetId,
            listOf(
                ::ForbiddenPublicDataClass,
                ::LibraryEntitiesShouldNotBePublic,
                ::LibraryCodeMustSpecifyReturnType,
            ),
        )
}
