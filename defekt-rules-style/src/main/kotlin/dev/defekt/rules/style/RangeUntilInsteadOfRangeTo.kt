package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * Reports calls to `..` operator instead of calls to `..<`.
 * `..<` is applicable in cases where the upper range value is described as
 * open ended range(or in case of integral types some value subtracted by 1).
 * `..<` helps to prevent off-by-one errors.
 *
 * <noncompliant>
 * for (i in 0..10 - 1) {}
 * val range = 0..10 - 1
 * </noncompliant>
 *
 * <compliant>
 * for (i in 0..<10) {}
 * val range = 0..<10
 * </compliant>
 */
class RangeUntilInsteadOfRangeTo(config: Config) : Rule(config, "A `..` call can be replaced with `..<`.") {

    override fun visitFile(file: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            when (node.tokenType) {
                KtNodeTypes.BINARY_EXPRESSION -> checkBinaryExpression(tree, node)
                KtNodeTypes.CALL_EXPRESSION -> checkCallExpression(tree, node)
            }
        }
    }

    private fun checkBinaryExpression(tree: LightTreeContext, node: LighterASTNode) {
        val parts = tree.children(node).filterNot { tree.isWhitespaceOrComment(it) }
        if (parts.size != 3) return
        val operationRef = parts[1]
        if (operationRef.tokenType == KtNodeTypes.OPERATION_REFERENCE &&
            tree.textOf(operationRef) == RANGE_TO_OPERATOR &&
            tree.isMinusOneExpression(parts[2])
        ) {
            report(node, "`$RANGE_TO_OPERATOR` call can be replaced with `..<`")
        }
    }

    private fun checkCallExpression(tree: LightTreeContext, node: LighterASTNode) {
        val callee = tree.firstChildOfType(node, KtNodeTypes.REFERENCE_EXPRESSION) ?: return
        if (tree.textOf(callee) != RANGE_TO) return
        val valueArgList = tree.firstChildOfType(node, KtNodeTypes.VALUE_ARGUMENT_LIST) ?: return
        val singleArg = tree.childrenOfType(valueArgList, KtNodeTypes.VALUE_ARGUMENT).singleOrNull() ?: return
        val argExpr = tree.children(singleArg).lastOrNull { !tree.isWhitespaceOrComment(it) } ?: return
        if (tree.isMinusOneExpression(argExpr)) {
            report(node, "`$RANGE_TO` call can be replaced with `..<`")
        }
    }

    private fun LightTreeContext.isMinusOneExpression(node: LighterASTNode): Boolean {
        if (node.tokenType != KtNodeTypes.BINARY_EXPRESSION) return false
        val parts = children(node).filterNot { isWhitespaceOrComment(it) }
        if (parts.size != 3) return false
        val operationRef = parts[1]
        val right = parts[2]
        return operationRef.tokenType == KtNodeTypes.OPERATION_REFERENCE &&
            textOf(operationRef) == "-" &&
            right.tokenType == KtNodeTypes.INTEGER_CONSTANT &&
            textOf(right) == "1"
    }

    private companion object {
        const val RANGE_TO_OPERATOR = ".."
        const val RANGE_TO = "rangeTo"
    }
}
