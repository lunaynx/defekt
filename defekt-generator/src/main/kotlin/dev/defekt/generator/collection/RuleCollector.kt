package dev.defekt.generator.collection

import org.jetbrains.kotlin.psi.KtFile

/**
 * Collects [Rule] metadata from Kotlin source files.
 */
class RuleCollector : Collector<Rule> {
    override val items: MutableList<Rule> = mutableListOf()

    override fun visit(file: KtFile) {
        val visitor = RuleVisitor()
        file.accept(visitor)

        if (visitor.containsRule) {
            val _ = items.add(visitor.getRule())
        }
    }
}
