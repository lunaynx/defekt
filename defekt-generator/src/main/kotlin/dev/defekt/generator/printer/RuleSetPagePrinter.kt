package dev.defekt.generator.printer

import dev.defekt.generator.collection.RuleSetPage
import dev.defekt.utils.markdown
import dev.defekt.utils.paragraph

/**
 * Renders a [RuleSetPage] into Markdown documentation.
 */
object RuleSetPagePrinter : DocumentationPrinter<RuleSetPage> {

    override fun print(item: RuleSetPage): String =
        markdown {
            paragraph { "Rule Set ID: `${item.ruleSet.name}`" }
            if (item.ruleSet.description.isNotEmpty()) {
                paragraph { item.ruleSet.description }
            } else {
                paragraph { "TODO: Specify description" }
            }
            markdown { ConfigurationsPrinter.print(item.ruleSet.configuration) }

            item.rules.forEach {
                markdown { RulePrinter.print(it) }
            }
        }
}
