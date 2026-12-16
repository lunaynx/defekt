package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * Destructuring declarations with too many entries are hard to read and understand.
 * To increase readability they should be refactored to reduce the number of entries or avoid using a destructuring
 * declaration.
 *
 * <noncompliant>
 * data class TooManyElements(val a: Int, val b: Int, val c: Int, val d: Int, val e: Int, val f: Int)
 * val (a, b, c, d, e, f) = TooManyElements(1, 2, 3, 4, 5, 6)
 * </noncompliant>
 *
 * <compliant>
 * data class FewerElements(val a: Int, val b: Int, val c: Int, val d: Int, val e: Int)
 * val (a, b, c, d, e) = TooManyElements(1, 2, 3, 4, 5)
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class DestructuringDeclarationWithTooManyEntries(config: Config) :
    Rule(config, "Too many entries in a destructuring declaration make the code hard to understand.") {

    @Configuration("maximum allowed elements in a destructuring declaration")
    private val maxDestructuringEntries: Int by config(5)

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.DESTRUCTURING_DECLARATION) {
                val entryCount = tree.childrenOfType(node, KtNodeTypes.DESTRUCTURING_DECLARATION_ENTRY).size
                if (entryCount > maxDestructuringEntries) {
                    val message = "The destructuring declaration contains $entryCount but only " +
                        "$maxDestructuringEntries are allowed."
                    report(Finding(Entity.from(node, fileContext), message))
                }
            }
        }
    }
}
