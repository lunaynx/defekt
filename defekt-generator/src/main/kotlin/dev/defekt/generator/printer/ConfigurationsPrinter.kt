package dev.defekt.generator.printer

import dev.defekt.generator.collection.Configuration
import dev.defekt.utils.bold
import dev.defekt.utils.code
import dev.defekt.utils.crossOut
import dev.defekt.utils.description
import dev.defekt.utils.h4
import dev.defekt.utils.item
import dev.defekt.utils.list
import dev.defekt.utils.markdown

internal object ConfigurationsPrinter : DocumentationPrinter<List<Configuration>> {

    override fun print(item: List<Configuration>): String {
        if (item.isEmpty()) return ""
        return markdown {
            h4 { "Configuration options:" }
            list {
                item.forEach {
                    val defaultValues = it.defaultValue.printAsMarkdownCode()
                    val defaultString = "(default: ${code { defaultValues }})"
                    if (it.isDeprecated()) {
                        item {
                            crossOut { code { it.name } } + " " + defaultString
                        }
                        description { "${bold { "Deprecated" }}: ${it.deprecated}" }
                    } else {
                        item {
                            code { it.name } + " " + defaultString
                        }
                    }
                    description { it.description }
                }
            }
        }
    }
}
