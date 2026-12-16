package dev.defekt.generator.printer.defaultconfig

import dev.defekt.api.Config
import dev.defekt.generator.collection.Configuration
import dev.defekt.generator.collection.Rule
import dev.defekt.generator.collection.RuleSetPage
import dev.defekt.generator.collection.RuleSetProvider
import dev.defekt.utils.YamlNode
import dev.defekt.utils.keyValue
import dev.defekt.utils.node

internal fun YamlNode.printRuleSetPage(ruleSetPage: RuleSetPage) {
    printRuleSet(ruleSetPage.ruleSet, ruleSetPage.rules)
}

internal fun YamlNode.printRuleSet(ruleSet: RuleSetProvider, rules: List<Rule>) {
    node(ruleSet.name) {
        keyValue { Config.ACTIVE_KEY to "${ruleSet.defaultActivationStatus.active}" }
        val ruleSetExclusion = exclusions.singleOrNull { ruleSet.name in it.ruleSets }
        if (ruleSetExclusion != null) {
            keyValue { Config.EXCLUDES_KEY to ruleSetExclusion.pattern }
        }

        ruleSet.configuration.forEach(::printConfiguration)

        rules.forEach(::printRule)

        emptyLine()
    }
}

internal fun YamlNode.printRule(rule: Rule) {
    if (rule.isDeprecated()) return

    node(rule.name) {
        keyValue { Config.ACTIVE_KEY to "${rule.defaultActivationStatus.active}" }
        if (rule.aliases.isNotEmpty()) {
            keyValue { Config.ALIASES_KEY to "[${rule.aliases.joinToString(separator = ", ") { "'$it'" }}]" }
        }
        val ruleExclusion = exclusions.singleOrNull { it.isExcluded(rule) }
        if (ruleExclusion != null) {
            keyValue { Config.EXCLUDES_KEY to ruleExclusion.pattern }
        }
        val ignoreAnnotated = ignoreAnnotatedDefaults.firstNotNullOfOrNull { it.getAnnotations(rule) }
        if (ignoreAnnotated != null) {
            keyValue {
                Config.IGNORE_ANNOTATED_KEY to ignoreAnnotated.joinToString(prefix = "[", postfix = "]") { "'$it'" }
            }
        }
        rule.configurations.forEach(::printConfiguration)
    }
}

internal fun YamlNode.printConfiguration(configuration: Configuration) {
    if (configuration.isDeprecated()) return
    configuration.defaultValue.printAsYaml(configuration.name, this)
}
