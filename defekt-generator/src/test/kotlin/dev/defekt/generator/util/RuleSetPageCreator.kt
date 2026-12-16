package dev.defekt.generator.util

import dev.defekt.generator.collection.Active
import dev.defekt.generator.collection.Configuration
import dev.defekt.generator.collection.DefaultValue.Companion.of
import dev.defekt.generator.collection.Inactive
import dev.defekt.generator.collection.Rule
import dev.defekt.generator.collection.RuleSetPage
import dev.defekt.generator.collection.RuleSetProvider

internal fun createRuleSetPage(): RuleSetPage {
    val rules = createRules()
    val ruleSetProvider =
        RuleSetProvider(
            name = "style",
            description = "style rule set",
            defaultActivationStatus = Active("1.0.0"),
            rules = rules.map { it.name },
            configuration = listOf(
                Configuration(
                    name = "rulesetconfig1",
                    description = "description rulesetconfig1",
                    defaultValue = of(true),
                    deprecated = null,
                ),
                Configuration(
                    name = "rulesetconfig2",
                    description = "description rulesetconfig2",
                    defaultValue = of(listOf("foo", "bar")),
                    deprecated = null,
                ),
                Configuration(
                    name = "deprecatedSimpleConfig",
                    description = "description deprecatedSimpleConfig",
                    defaultValue = of(true),
                    deprecated = "is deprecated",
                ),
                Configuration(
                    name = "deprecatedListConfig",
                    description = "description deprecatedListConfig",
                    defaultValue = of(listOf("foo", "bar")),
                    deprecated = "is deprecated",
                ),
                Configuration(
                    name = "rulesetconfig3",
                    description = "description rulesetconfig2",
                    defaultValue = of(listOf("first", "se*cond")),
                    deprecated = null,
                ),
            ),
        )
    return RuleSetPage(ruleSetProvider, rules)
}

internal fun createRules(): List<Rule> {
    val rule1 = Rule(
        name = "MagicNumber",
        description = "a wildcard import",
        nonCompliantCodeExample = "import foo.*",
        compliantCodeExample = "import foo.bar",
        defaultActivationStatus = Active(since = "1.0.0"),
        aliases = listOf("alias1", "alias2"),
        parent = "",
        configurations = listOf(
            Configuration("conf1", "a config option", of("foo"), null),
            Configuration("conf2", "deprecated config", of(false), "use conf1 instead"),
            Configuration("conf3", "list config", of(listOf("a", "b")), null),
            Configuration("conf4", "deprecated list config", of(listOf("a", "b")), "use conf3 instead"),
        ),
    )
    val rule2 = Rule(
        name = "EqualsNull",
        description = "equals null",
        nonCompliantCodeExample = "",
        compliantCodeExample = "",
        defaultActivationStatus = Inactive,
        aliases = emptyList(),
        parent = "WildcardImport",
        configurations = emptyList(),
    )
    val rule3 = Rule(
        name = "NoUnitKeyword",
        description = "removes :Unit",
        nonCompliantCodeExample = "fun stuff(): Unit {}",
        compliantCodeExample = "fun stuff() {}",
        defaultActivationStatus = Active(since = "1.16.0"),
        aliases = emptyList(),
        parent = "",
        configurations = emptyList(),
    )
    val rule4 = Rule(
        name = "DuplicateCaseInWhenExpression",
        description = "Duplicated `case` statements in a `when` expression detected.",
        nonCompliantCodeExample = "fun stuff(): Unit {}",
        compliantCodeExample = "fun stuff() {}",
        defaultActivationStatus = Active(since = "1.16.0"),
        aliases = emptyList(),
        parent = "",
        deprecationMessage = "is deprecated",
    )
    return listOf(rule1, rule2, rule3, rule4)
}
