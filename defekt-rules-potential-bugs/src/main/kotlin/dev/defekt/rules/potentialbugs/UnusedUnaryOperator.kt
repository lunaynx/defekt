package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.builtins.StandardNames
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirPropertyAccessor
import org.jetbrains.kotlin.fir.declarations.FirVariable
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirCall
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Detects unused unary operators.
 *
 * <noncompliant>
 * val x = 1 + 2
 *     + 3 + 4
 * println(x) // 3
 * </noncompliant>
 *
 * <compliant>
 * val x = 1 + 2 + 3 + 4
 * println(x) // 10
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UnusedUnaryOperator(config: Config) :
    Rule(
        config,
        "This unary operator is unused.",
    ) {

    private val parentStack = ArrayDeque<FirElement>()

    override fun preVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun visitElement(element: FirElement) {
        parentStack.addLast(element)
        try {
            element.acceptChildren(this)
        } finally {
            val _ = parentStack.removeLast()
        }
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (functionCall.isBuiltInUnaryPlusOrMinus()) {
            checkUnaryExpression(functionCall)
        }
        visitElement(functionCall)
    }

    override fun visitLiteralExpression(literalExpression: FirLiteralExpression) {
        // Kotlin FIR folds prefix unary minus/plus on numeric literals into FirLiteralExpression
        if (literalExpression.isUnaryPrefixLiteral()) {
            checkUnaryExpression(literalExpression)
        }
        visitElement(literalExpression)
    }

    private fun checkUnaryExpression(expression: FirExpression) {
        val tree = lightTree ?: return
        val source = expression.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        if (source.elementType != KtNodeTypes.PREFIX_EXPRESSION) return

        val prefixNode = source.lighterASTNode
        if (!hasUnaryPlusOrMinusOperator(prefixNode, tree)) return
        if (!hasPrecedingNewline(prefixNode, tree)) return

        val (parentOrSelf, parentIndex) = topEnclosingBinaryExpression(expression)
        if (isUsedAsExpression(parentOrSelf, parentIndex)) return

        val text = tree.sourceTextOf(parentOrSelf) ?: tree.textOf(prefixNode)
        report(expression, "This '$text' is not used")
    }

    private fun FirFunctionCall.isBuiltInUnaryPlusOrMinus(): Boolean {
        if (origin != FirFunctionCallOrigin.Operator) return false
        if (source?.elementType != KtNodeTypes.PREFIX_EXPRESSION) return false
        val symbol = calleeSymbol() as? FirNamedFunctionSymbol ?: return false
        val name = symbol.name.asString()
        if (name != "unaryPlus" && name != "unaryMinus") return false
        val classId = symbol.callableId.classId ?: return false
        return classId.packageFqName.startsWith(StandardNames.BUILT_INS_PACKAGE_NAME)
    }

    private fun FirLiteralExpression.isUnaryPrefixLiteral(): Boolean =
        source?.kind == KtRealSourceElementKind && source?.elementType == KtNodeTypes.PREFIX_EXPRESSION

    private fun hasUnaryPlusOrMinusOperator(prefixNode: LighterASTNode, tree: LightTreeContext): Boolean {
        val opRef = tree.firstChildOfType(prefixNode, KtNodeTypes.OPERATION_REFERENCE) ?: return false
        return tree.firstChildOfType(opRef, KtTokens.PLUS) != null ||
            tree.firstChildOfType(opRef, KtTokens.MINUS) != null
    }

    private fun topEnclosingBinaryExpression(expression: FirExpression): Pair<FirElement, Int> {
        var current: FirElement = expression
        var parentIndex = parentStack.size - 1
        while (parentIndex >= 0) {
            val candidate = parentStack[parentIndex]
            if (candidate.source?.elementType == KtNodeTypes.BINARY_EXPRESSION) {
                current = candidate
                parentIndex--
            } else {
                break
            }
        }
        return current to parentIndex
    }

    private fun isUsedAsExpression(element: FirElement, parentIndex: Int): Boolean {
        if (parentIndex < 0) return false
        val parent = parentStack[parentIndex]
        return when (parent) {
            is FirBlock -> {
                if (parent.statements.lastOrNull() !== element) {
                    false
                } else {
                    val grandParent = if (parentIndex > 0) parentStack[parentIndex - 1] else null
                    when (grandParent) {
                        is FirNamedFunction,
                        is FirConstructor,
                        is FirAnonymousInitializer,
                        is FirPropertyAccessor,
                        is FirLoop,
                        -> false

                        is FirAnonymousFunction -> true
                        else -> isUsedAsExpression(parent, parentIndex - 1)
                    }
                }
            }

            is FirWhenBranch -> {
                if (parent.condition === element) {
                    true
                } else {
                    isUsedAsExpression(parent, parentIndex - 1)
                }
            }

            is FirWhenExpression -> {
                if (parent.subjectVariable?.initializer === element) {
                    true
                } else {
                    isUsedAsExpression(parent, parentIndex - 1)
                }
            }

            is FirTryExpression -> {
                if (parent.finallyBlock === element) {
                    false
                } else {
                    isUsedAsExpression(parent, parentIndex - 1)
                }
            }

            is FirCatch -> isUsedAsExpression(parent, parentIndex - 1)

            is FirVariableAssignment,
            is FirVariable,
            is FirReturnExpression,
            is FirThrowExpression,
            is FirAnnotation,
            is FirCall,
            is FirQualifiedAccessExpression,
            is FirExpression,
            -> true

            else -> false
        }
    }

    private fun hasPrecedingNewline(node: LighterASTNode, tree: LightTreeContext): Boolean {
        var leaf = previousLeaf(node, tree)
        while (leaf != null && tree.isWhitespaceOrComment(leaf)) {
            if ((leaf.tokenType == KtTokens.WHITE_SPACE || leaf.tokenType == TokenType.WHITE_SPACE) &&
                tree.textOf(leaf).contains('\n')
            ) {
                return true
            }
            leaf = previousLeaf(leaf, tree)
        }
        return false
    }

    private fun previousLeaf(node: LighterASTNode, tree: LightTreeContext): LighterASTNode? {
        var current: LighterASTNode? = node
        while (current != null) {
            val prevSibling = tree.previousSibling(current)
            if (prevSibling != null) {
                return lastLeafOf(prevSibling, tree)
            }
            current = tree.parent(current)
        }
        return null
    }

    private fun lastLeafOf(node: LighterASTNode, tree: LightTreeContext): LighterASTNode {
        var current = node
        while (true) {
            val children = tree.children(current)
            if (children.isEmpty()) return current
            current = children.last()
        }
    }
}
