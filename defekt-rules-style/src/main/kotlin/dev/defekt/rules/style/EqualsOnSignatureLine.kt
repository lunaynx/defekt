package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Requires that the equals sign, when used for an expression style function, is on the same line as the
 * rest of the function signature.
 *
 * <noncompliant>
 * fun stuff(): Int
 *     = 5
 *
 * fun <V> foo(): Int where V : Int
 *     = 5
 * </noncompliant>
 *
 * <compliant>
 * fun stuff() = 5
 *
 * fun stuff() =
 *     foo.bar()
 *
 * fun <V> foo(): Int where V : Int = 5
 * </compliant>
 */
class EqualsOnSignatureLine(config: Config) : Rule(config, MESSAGE) {

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        val tree = lightTree
        val source = namedFunction.source
        if (tree != null && source != null && source.kind is KtRealSourceElementKind) {
            val children = tree.children(source.lighterASTNode)
            val equalsIndex = children.indexOfFirst { it.tokenType == KtTokens.EQ }
            if (equalsIndex > 0) {
                val equalsToken = children[equalsIndex]
                val prevCodeNode = children.subList(0, equalsIndex)
                    .lastOrNull { !tree.isWhitespaceOrComment(it) }
                if (prevCodeNode != null) {
                    val prevEndOffset = (tree.endOffset(prevCodeNode) - 1).coerceAtLeast(tree.startOffset(prevCodeNode))
                    val prevLine = tree.lineAndColumn(prevEndOffset).line
                    val equalsLine = tree.lineAndColumn(tree.startOffset(equalsToken)).line
                    if (equalsLine > prevLine) {
                        report(Finding(Entity.from(equalsToken, fileContext), MESSAGE))
                    }
                }
            }
        }
        super.visitNamedFunction(namedFunction)
    }

    private companion object {
        const val MESSAGE = "Equals signs for expression style functions should be on the same line as the signature."
    }
}
