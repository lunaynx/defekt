package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.TokenType
import org.jetbrains.kotlin.com.intellij.psi.tree.IElementType
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lang.BinaryOperationPrecedence
import org.jetbrains.kotlin.lexer.KtToken
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule reports unnecessary parentheses around expressions.
 * These unnecessary parentheses can safely be removed.
 *
 * Added in v1.0.0.RC4
 *
 * <noncompliant>
 * val local = (5 + 3)
 *
 * if ((local == 8)) { }
 *
 * fun foo() {
 *     function({ input -> println(input) })
 * }
 * </noncompliant>
 *
 * <compliant>
 * val local = 5 + 3
 *
 * if (local == 8) { }
 *
 * fun foo() {
 *     function { input -> println(input) }
 * }
 * </compliant>
 */
class UnnecessaryParentheses(config: Config) :
    Rule(config, "Unnecessary parentheses don't add any value to the code and should be removed.") {

    @Configuration(
        "allow parentheses when not strictly required but precedence may be unclear, such as `(a && b) || c`"
    )
    private val allowForUnclearPrecedence: Boolean by config(defaultValue = false)

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.PARENTHESIZED) {
                checkParenthesized(tree, node)
            }
        }
    }

    private fun checkParenthesized(tree: LightTreeContext, parenNode: LighterASTNode) {
        val inner = tree.innerExpression(parenNode) ?: return
        val parent = tree.parent(parenNode) ?: return

        if (parent.tokenType == KtNodeTypes.DELEGATED_SUPER_TYPE_ENTRY) return
        if (tree.areParenthesesNecessary(inner, parenNode, parent)) return

        if (allowForUnclearPrecedence && tree.isBinaryOperationPrecedenceUnclearWithParent(inner)) return
        if (allowForUnclearPrecedence && tree.isUnaryOperationPrecedenceUnclear(parenNode, inner)) return
        if (allowForUnclearPrecedence && tree.isFloatWithoutIntegerPartAroundRange(parenNode, inner)) return

        val deparenthesized = tree.deparenthesize(parenNode)
        val message = "Parentheses in ${tree.textOf(parenNode)} are unnecessary and can be replaced with: " +
            tree.textOf(deparenthesized)
        report(parenNode, message)
    }

    companion object {
        private val MAX_PRIORITY = BinaryOperationPrecedence.entries.size + 3

        private val CONSTANT_NODE_TYPES: Set<IElementType> = setOf(
            KtNodeTypes.BOOLEAN_CONSTANT,
            KtNodeTypes.INTEGER_CONSTANT,
            KtNodeTypes.FLOAT_CONSTANT,
            KtNodeTypes.CHARACTER_CONSTANT,
            KtNodeTypes.NULL,
        )

        private val DECLARATION_NODE_TYPES: Set<IElementType> = setOf(
            KtNodeTypes.CLASS,
            KtNodeTypes.OBJECT_DECLARATION,
            KtNodeTypes.FUN,
            KtNodeTypes.PROPERTY,
            KtNodeTypes.TYPEALIAS,
            KtNodeTypes.ENUM_ENTRY,
            KtNodeTypes.SECONDARY_CONSTRUCTOR,
            KtNodeTypes.PRIMARY_CONSTRUCTOR,
            KtNodeTypes.CLASS_INITIALIZER,
            KtNodeTypes.DESTRUCTURING_DECLARATION,
        )

        private val STATEMENT_EXPRESSION_TYPES: Set<IElementType> = setOf(
            KtNodeTypes.FOR,
            KtNodeTypes.WHILE,
            KtNodeTypes.DO_WHILE,
        )

        private val EXPRESSION_NODE_TYPES: Set<IElementType> = setOf(
            KtNodeTypes.PARENTHESIZED,
            KtNodeTypes.BINARY_EXPRESSION,
            KtNodeTypes.BINARY_WITH_TYPE,
            KtNodeTypes.IS_EXPRESSION,
            KtNodeTypes.PREFIX_EXPRESSION,
            KtNodeTypes.POSTFIX_EXPRESSION,
            KtNodeTypes.DOT_QUALIFIED_EXPRESSION,
            KtNodeTypes.SAFE_ACCESS_EXPRESSION,
            KtNodeTypes.CALL_EXPRESSION,
            KtNodeTypes.ARRAY_ACCESS_EXPRESSION,
            KtNodeTypes.CLASS_LITERAL_EXPRESSION,
            KtNodeTypes.CALLABLE_REFERENCE_EXPRESSION,
            KtNodeTypes.LABELED_EXPRESSION,
            KtNodeTypes.ANNOTATED_EXPRESSION,
            KtNodeTypes.RETURN,
            KtNodeTypes.THROW,
            KtNodeTypes.BREAK,
            KtNodeTypes.CONTINUE,
            KtNodeTypes.IF,
            KtNodeTypes.WHEN,
            KtNodeTypes.TRY,
            KtNodeTypes.FOR,
            KtNodeTypes.WHILE,
            KtNodeTypes.DO_WHILE,
            KtNodeTypes.LAMBDA_EXPRESSION,
            KtNodeTypes.OBJECT_LITERAL,
            KtNodeTypes.COLLECTION_LITERAL_EXPRESSION,
            KtNodeTypes.REFERENCE_EXPRESSION,
            KtNodeTypes.OPERATION_REFERENCE,
            KtNodeTypes.THIS_EXPRESSION,
            KtNodeTypes.SUPER_EXPRESSION,
            KtNodeTypes.STRING_TEMPLATE,
            KtNodeTypes.FUN,
            KtNodeTypes.PROPERTY,
            KtNodeTypes.CLASS,
            KtNodeTypes.OBJECT_DECLARATION,
        ) + CONSTANT_NODE_TYPES

        private val UNARY_UNCLEAR_OPS: Set<IElementType> = setOf(
            KtTokens.PLUS,
            KtTokens.MINUS,
            KtTokens.EXCL,
            KtTokens.PLUSPLUS,
            KtTokens.MINUSMINUS,
        )

        private val INC_DEC_OPS: Set<IElementType> = setOf(
            KtTokens.PLUSPLUS,
            KtTokens.MINUSMINUS,
        )

        // maps child binary operator tokens to parent binary operator tokens with unclear relative precedence
        private val childToUnclearPrecedenceParentsMapping: Map<IElementType, Set<IElementType>> = arrayOf(
            BinaryOperationPrecedence.ELVIS to arrayOf(
                BinaryOperationPrecedence.EQUALITY,
                BinaryOperationPrecedence.COMPARISON,
                BinaryOperationPrecedence.IN_OR_IS,
            ),
            BinaryOperationPrecedence.INFIX to arrayOf(
                BinaryOperationPrecedence.ELVIS,
                BinaryOperationPrecedence.INFIX,
            ),
            BinaryOperationPrecedence.MULTIPLICATIVE to arrayOf(
                BinaryOperationPrecedence.ADDITIVE,
                BinaryOperationPrecedence.RANGE,
                BinaryOperationPrecedence.ELVIS,
            ),
            BinaryOperationPrecedence.ADDITIVE to arrayOf(
                BinaryOperationPrecedence.RANGE,
                BinaryOperationPrecedence.ELVIS,
            ),
            BinaryOperationPrecedence.CONJUNCTION to arrayOf(BinaryOperationPrecedence.DISJUNCTION),
        )
            .onEach { (child, parents) ->
                parents.forEach { check(child <= it) }
            }
            .flatMap { (child, parents) ->
                child.tokens.map { childOp ->
                    childOp to parents.flatMapTo(mutableSetOf()) { parentOp -> parentOp.tokens.toList() }
                }
            }
            .toMap()

        private fun LightTreeContext.innerExpression(parenNode: LighterASTNode): LighterASTNode? =
            children(parenNode).firstOrNull { child ->
                child.tokenType != KtTokens.LPAR &&
                    child.tokenType != KtTokens.RPAR &&
                    !isWhitespaceOrComment(child)
            }

        private fun LightTreeContext.deparenthesize(node: LighterASTNode): LighterASTNode {
            var current = node
            while (current.tokenType == KtNodeTypes.PARENTHESIZED) {
                current = innerExpression(current) ?: break
            }
            return current
        }

        private fun LightTreeContext.meaningfulChildren(node: LighterASTNode): List<LighterASTNode> =
            children(node).filterNot(::isWhitespaceOrComment)

        private fun LightTreeContext.operationToken(node: LighterASTNode): IElementType? {
            val opRef = firstChildOfType(node, KtNodeTypes.OPERATION_REFERENCE) ?: return null
            return meaningfulChildren(opRef).firstOrNull()?.tokenType
        }

        private fun LightTreeContext.binaryLeft(node: LighterASTNode): LighterASTNode? =
            meaningfulChildren(node).firstOrNull()

        private fun LightTreeContext.binaryRight(node: LighterASTNode): LighterASTNode? {
            val parts = meaningfulChildren(node)
            return if (parts.size >= 3) parts[2] else null
        }

        private fun LightTreeContext.qualifiedReceiver(node: LighterASTNode): LighterASTNode? =
            meaningfulChildren(node).firstOrNull()

        private fun LightTreeContext.qualifiedSelector(node: LighterASTNode): LighterASTNode? {
            val parts = meaningfulChildren(node)
            return parts.lastOrNull()?.takeIf { parts.size >= 2 && it !== parts.first() }
        }

        private fun LightTreeContext.binaryOpForUnclearCheck(node: LighterASTNode): IElementType? =
            when (node.tokenType) {
                KtNodeTypes.BINARY_EXPRESSION -> {
                    operationToken(node)?.takeUnless { it in KtTokens.ALL_ASSIGNMENTS }
                }

                KtNodeTypes.BINARY_WITH_TYPE, KtNodeTypes.IS_EXPRESSION -> operationToken(node)

                else -> null
            }

        private fun LightTreeContext.firstNonParenParent(node: LighterASTNode): LighterASTNode? {
            var current = parent(node)
            while (current != null && current.tokenType == KtNodeTypes.PARENTHESIZED) {
                current = parent(current)
            }
            return current
        }

        private fun LightTreeContext.isBinaryOperationPrecedenceUnclearWithParent(inner: LighterASTNode): Boolean {
            val innerOp = binaryOpForUnclearCheck(inner) ?: return false
            val outerOp = firstNonParenParent(inner)?.let { binaryOpForUnclearCheck(it) } ?: return false
            return childToUnclearPrecedenceParentsMapping[innerOp]?.contains(outerOp) == true
        }

        private fun LightTreeContext.isUnaryOperationPrecedenceUnclear(
            parenNode: LighterASTNode,
            inner: LighterASTNode,
        ): Boolean {
            val parentNode = parent(parenNode) ?: return false
            if (parentNode.tokenType != KtNodeTypes.PREFIX_EXPRESSION) return false
            val parentOp = operationToken(parentNode) ?: return false
            if (parentOp in INC_DEC_OPS &&
                inner.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION &&
                qualifiedReceiver(inner)?.tokenType in CONSTANT_NODE_TYPES
            ) {
                return false
            }
            return parentOp in UNARY_UNCLEAR_OPS
        }

        private fun LightTreeContext.isFloatWithoutIntegerPartAroundRange(
            parenNode: LighterASTNode,
            inner: LighterASTNode,
        ): Boolean {
            val parentNode = parent(parenNode) ?: return false
            if (parentNode.tokenType != KtNodeTypes.BINARY_EXPRESSION) return false
            if (operationToken(parentNode) != KtTokens.RANGE) return false
            if (inner.tokenType != KtNodeTypes.FLOAT_CONSTANT) return false
            if (binaryRight(parentNode) !== parenNode) return false
            return textOf(inner).startsWith(".")
        }

        private fun LightTreeContext.getPriority(node: LighterASTNode): Int {
            val type = node.tokenType
            if (type == KtNodeTypes.SUPER_EXPRESSION) return MAX_PRIORITY
            if (type == KtNodeTypes.POSTFIX_EXPRESSION ||
                type == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
                type == KtNodeTypes.SAFE_ACCESS_EXPRESSION ||
                type == KtNodeTypes.CALL_EXPRESSION ||
                type == KtNodeTypes.ARRAY_ACCESS_EXPRESSION ||
                type == KtNodeTypes.CLASS_LITERAL_EXPRESSION ||
                type == KtNodeTypes.CALLABLE_REFERENCE_EXPRESSION
            ) {
                return MAX_PRIORITY - 1
            }
            if (type == KtNodeTypes.PREFIX_EXPRESSION ||
                type == KtNodeTypes.LABELED_EXPRESSION ||
                type == KtNodeTypes.IF
            ) {
                return MAX_PRIORITY - 2
            }
            val op = operationToken(node)
            if (op is KtToken) {
                val precedence = BinaryOperationPrecedence.TOKEN_TO_BINARY_PRECEDENCE_MAP[op]
                if (precedence != null) {
                    return MAX_PRIORITY - 3 - precedence.ordinal
                }
            }
            if (type in DECLARATION_NODE_TYPES || type in STATEMENT_EXPRESSION_TYPES) {
                return 0
            }
            return MAX_PRIORITY
        }

        private fun LightTreeContext.areParenthesesNecessary(
            inner: LighterASTNode,
            parenNode: LighterASTNode,
            parent: LighterASTNode,
        ): Boolean {
            val parentType = parent.tokenType
            val innerType = inner.tokenType

            if (parentType == KtNodeTypes.DELEGATED_SUPER_TYPE_ENTRY) return true
            if (parentType == KtNodeTypes.PARENTHESIZED || innerType == KtNodeTypes.PARENTHESIZED) return false
            if (parentType == KtNodeTypes.PACKAGE_DIRECTIVE) return false
            if (parentType == KtNodeTypes.WHEN || innerType == KtNodeTypes.WHEN) return false
            if (parentType == KtNodeTypes.COLLECTION_LITERAL_EXPRESSION) return false

            if (innerType == KtNodeTypes.IF) {
                if (parentType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
                    parentType == KtNodeTypes.SAFE_ACCESS_EXPRESSION
                ) {
                    return true
                }
                var current: LighterASTNode? = parent
                while (current != null &&
                    current.tokenType != KtNodeTypes.BLOCK &&
                    current.tokenType !in DECLARATION_NODE_TYPES &&
                    current.tokenType !in STATEMENT_EXPRESSION_TYPES &&
                    current !== root
                ) {
                    if (endOffset(current) != endOffset(parenNode)) {
                        return current.tokenType != KtNodeTypes.PARENTHESIZED &&
                            current.tokenType != KtNodeTypes.VALUE_ARGUMENT_LIST
                    }
                    current = parent(current)
                }
            }

            if (innerType == KtNodeTypes.LAMBDA_EXPRESSION) {
                val prev = previousMeaningfulSibling(parenNode)
                if (prev != null && endsWithParenthesisOrCall(prev)) return true
            }

            if (parentType == KtNodeTypes.CALL_EXPRESSION &&
                meaningfulChildren(parent).firstOrNull() === parenNode
            ) {
                return areCallCalleeParenthesesNecessary(inner, parent)
            }

            if (parentType == KtNodeTypes.VALUE_ARGUMENT &&
                isAmbiguousGenericArgument(inner, parent)
            ) {
                return true
            }

            val innerOp = operationToken(inner)
            if (innerType == KtNodeTypes.BINARY_EXPRESSION) {
                if (parentType == KtNodeTypes.BINARY_EXPRESSION &&
                    binaryRight(inner)?.tokenType == KtNodeTypes.RETURN
                ) {
                    return true
                }
                if (innerOp != KtTokens.ELVIS &&
                    parentType != KtNodeTypes.VALUE_ARGUMENT &&
                    parentType != KtNodeTypes.VALUE_PARAMETER &&
                    parentType != KtNodeTypes.LONG_STRING_TEMPLATE_ENTRY &&
                    parentType != KtNodeTypes.CONDITION &&
                    isKeepBinaryExpressionParenthesized(inner)
                ) {
                    return true
                }
            }

            if (parentType !in EXPRESSION_NODE_TYPES) return false

            val parentOp = operationToken(parent)
            if (parentType == KtNodeTypes.RETURN &&
                (innerType == KtNodeTypes.LABELED_EXPRESSION || innerType == KtNodeTypes.ANNOTATED_EXPRESSION)
            ) {
                return true
            }
            if (innerType == KtNodeTypes.BINARY_WITH_TYPE && parentOp == KtTokens.LT) return true
            if (parentType == KtNodeTypes.LABELED_EXPRESSION) return false
            if (parentType == KtNodeTypes.BINARY_EXPRESSION &&
                parentOp == KtTokens.ELVIS &&
                innerType != KtNodeTypes.BINARY_EXPRESSION &&
                binaryRight(parent) === parenNode
            ) {
                return false
            }
            if (parentType == KtNodeTypes.BINARY_EXPRESSION &&
                parentOp == KtTokens.EQ &&
                innerType == KtNodeTypes.FUN &&
                binaryRight(parent) === parenNode
            ) {
                return false
            }

            val innerPriority = getPriority(inner)
            val parentPriority = getPriority(parent)
            if (innerPriority == parentPriority) {
                if (parentType == KtNodeTypes.BINARY_EXPRESSION) {
                    if (innerOp == KtTokens.ANDAND || innerOp == KtTokens.OROR) return false
                    return binaryRight(parent) === parenNode
                }
                if (parentType == KtNodeTypes.PREFIX_EXPRESSION && innerType == KtNodeTypes.PREFIX_EXPRESSION) {
                    return when (parentOp) {
                        KtTokens.PLUS -> innerOp == KtTokens.PLUS || innerOp == KtTokens.PLUSPLUS
                        KtTokens.MINUS -> innerOp == KtTokens.MINUS || innerOp == KtTokens.MINUSMINUS
                        else -> false
                    }
                }
                return false
            }
            return innerPriority < parentPriority
        }

        private fun LightTreeContext.areCallCalleeParenthesesNecessary(
            inner: LighterASTNode,
            callNode: LighterASTNode,
        ): Boolean {
            var target = inner
            if (target.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION) {
                qualifiedSelector(target)?.let { target = it }
            }
            val targetType = target.tokenType
            if (targetType == KtNodeTypes.REFERENCE_EXPRESSION || targetType == KtNodeTypes.OPERATION_REFERENCE) {
                return false
            }
            val callParent = parent(callNode)
            if (callParent != null &&
                (
                    callParent.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION ||
                        callParent.tokenType == KtNodeTypes.SAFE_ACCESS_EXPRESSION
                    ) &&
                qualifiedSelector(callParent) === callNode
            ) {
                return true
            }
            if (targetType == KtNodeTypes.CALL_EXPRESSION &&
                firstChildOfType(callNode, KtNodeTypes.VALUE_ARGUMENT_LIST) == null
            ) {
                return true
            }
            return targetType != KtNodeTypes.THIS_EXPRESSION &&
                targetType != KtNodeTypes.ARRAY_ACCESS_EXPRESSION &&
                targetType !in CONSTANT_NODE_TYPES &&
                targetType != KtNodeTypes.STRING_TEMPLATE &&
                targetType != KtNodeTypes.CALL_EXPRESSION
        }

        private fun LightTreeContext.isAmbiguousGenericArgument(
            inner: LighterASTNode,
            argNode: LighterASTNode,
        ): Boolean {
            if (inner.tokenType != KtNodeTypes.BINARY_EXPRESSION || operationToken(inner) != KtTokens.LT) {
                return false
            }
            var sibling = nextSibling(argNode)
            while (sibling != null && sibling.tokenType != KtNodeTypes.VALUE_ARGUMENT) {
                sibling = nextSibling(sibling)
            }
            val nextArgExpr = sibling?.let { arg ->
                meaningfulChildren(arg).lastOrNull { it.tokenType in EXPRESSION_NODE_TYPES }
            } ?: return false
            return nextArgExpr.tokenType == KtNodeTypes.BINARY_EXPRESSION &&
                operationToken(nextArgExpr) == KtTokens.GT
        }

        private fun LightTreeContext.previousMeaningfulSibling(node: LighterASTNode): LighterASTNode? {
            var sibling = previousSibling(node)
            while (sibling != null && isWhitespaceOrComment(sibling)) {
                sibling = previousSibling(sibling)
            }
            return sibling
        }

        private fun LightTreeContext.endsWithParenthesisOrCall(node: LighterASTNode): Boolean {
            if (textOf(node).endsWith(")") || node.tokenType == KtNodeTypes.CALL_EXPRESSION) return true
            val lastChild = children(node).lastOrNull() ?: return false
            return endsWithParenthesisOrCall(lastChild)
        }

        private fun LightTreeContext.isKeepBinaryExpressionParenthesized(binaryNode: LighterASTNode): Boolean {
            for (child in children(binaryNode)) {
                if (child.tokenType == KtNodeTypes.OPERATION_REFERENCE) break
                if ((child.tokenType == KtTokens.WHITE_SPACE || child.tokenType == TokenType.WHITE_SPACE) &&
                    textOf(child).contains('\n')
                ) {
                    return true
                }
            }
            val right = binaryRight(binaryNode)
            if (right != null &&
                right.tokenType == KtNodeTypes.BINARY_EXPRESSION &&
                isKeepBinaryExpressionParenthesized(right)
            ) {
                return true
            }
            val left = binaryLeft(binaryNode)
            return left != null &&
                left.tokenType == KtNodeTypes.BINARY_EXPRESSION &&
                isKeepBinaryExpressionParenthesized(left)
        }
    }
}
