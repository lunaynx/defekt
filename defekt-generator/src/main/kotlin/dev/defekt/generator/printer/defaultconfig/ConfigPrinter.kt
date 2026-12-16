package dev.defekt.generator.printer.defaultconfig

import dev.defekt.generator.collection.RuleSetPage
import dev.defekt.generator.printer.DocumentationPrinter
import dev.defekt.utils.yaml

/**
 * Renders collected [RuleSetPage]s into default defekt YAML configuration format.
 */
object ConfigPrinter : DocumentationPrinter<List<RuleSetPage>> {

    override fun print(item: List<RuleSetPage>): String =
        yaml {
            item.sortedBy { it.ruleSet.name }
                .forEach { printRuleSetPage(it) }
        }
}
