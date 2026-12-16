package dev.defekt.generator.printer

import dev.defekt.generator.collection.Active
import dev.defekt.generator.collection.Rule
import dev.defekt.utils.MarkdownContent
import dev.defekt.utils.bold
import dev.defekt.utils.codeBlock
import dev.defekt.utils.crossOut
import dev.defekt.utils.h3
import dev.defekt.utils.h4
import dev.defekt.utils.markdown
import dev.defekt.utils.paragraph

internal object RulePrinter : DocumentationPrinter<Rule> {

    private val javaAutolinkRegex = Regex("""\[((?:java|javax)\.[\w.]+)](?!\()""")

    override fun print(item: Rule): String =
        markdown {
            if (item.isDeprecated()) {
                h3 { crossOut { item.name } }
                paragraph { item.deprecationMessage.orEmpty() }
            } else {
                h3 { item.name }
            }

            if (item.description.isNotEmpty()) {
                paragraph { item.description.withJavadocLinks() }
            } else {
                paragraph { "TODO: Specify description" }
            }

            paragraph {
                "${bold { "Active by default" }}: ${if (item.defaultActivationStatus.active) "Yes" else "No"}" +
                    ((item.defaultActivationStatus as? Active)?.let { " - Since v${it.since}" }.orEmpty())
            }

            if (item.aliases.isNotEmpty()) {
                paragraph {
                    "${bold { "Aliases" }}: ${item.aliases.joinToString(", ")}"
                }
            }

            markdown { ConfigurationsPrinter.print(item.configurations) }

            printRuleCodeExamples(item)
        }

    // rewrite KDoc autolinks to Java SE types into javadoc links while leaving markdown links untouched
    private fun String.withJavadocLinks(): String =
        javaAutolinkRegex.replace(this) { match ->
            val reference = match.groupValues[1]
            val segments = reference.split('.')
            val classIndex = segments.indexOfFirst { it.first().isUpperCase() }
            if (classIndex == -1) {
                match.value
            } else {
                val packagePath = segments.take(classIndex).joinToString("/")
                val classChain = mutableListOf(segments[classIndex])
                var next = classIndex + 1
                while (next < segments.size &&
                    segments[next].first().isUpperCase() &&
                    segments[next] != segments[next].uppercase()
                ) {
                    val _ = classChain.add(segments[next])
                    next++
                }
                val anchor = segments.drop(next).joinToString(".")
                    .let { if (it.isEmpty()) "" else "#$it" }
                val url = "https://docs.oracle.com/javase/8/docs/api/" +
                    "$packagePath/${classChain.joinToString(".")}.html$anchor"
                "[`$reference`]($url)"
            }
        }

    private fun MarkdownContent.printRuleCodeExamples(rule: Rule) {
        if (rule.nonCompliantCodeExample.isNotEmpty()) {
            h4 { "Noncompliant Code:" }
            paragraph { codeBlock { rule.nonCompliantCodeExample } }
        }

        if (rule.compliantCodeExample.isNotEmpty()) {
            h4 { "Compliant Code:" }
            paragraph { codeBlock { rule.compliantCodeExample } }
        }
    }
}
