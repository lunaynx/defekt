package dev.defekt.rules.comments

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.RuleSet
import dev.defekt.api.RuleSetId
import dev.defekt.api.internal.DefaultRuleSetProvider

/**
 * This rule set provides rules that address issues in comments and documentation
 * of the code.
 */
@ActiveByDefault(since = "1.0.0")
class CommentSmellProvider : DefaultRuleSetProvider {

    override val ruleSetId = RuleSetId("comments")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::DocumentationOverPrivateFunction,
                ::DocumentationOverPrivateProperty,
                ::DeprecatedBlockTag,
                ::EndOfSentenceFormat,
                ::OutdatedDocumentation,
                ::UndocumentedPublicClass,
                ::UndocumentedPublicFunction,
                ::UndocumentedPublicProperty,
                ::AbsentOrWrongFileLicense,
                ::KDocReferencesNonPublicProperty,
            )
        )
}
