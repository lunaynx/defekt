package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.pathGlobToRegex
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Restrict the number of returns allowed in methods.
 *
 * Having many exit points in a function can be confusing and impacts readability of the
 * code.
 *
 * <noncompliant>
 * fun foo(i: Int): String {
 *     when (i) {
 *         1 -> return "one"
 *         2 -> return "two"
 *         else -> return "other"
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(i: Int): String {
 *     return when (i) {
 *         1 -> "one"
 *         2 -> "two"
 *         else -> "other"
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class ReturnCount(config: Config) : Rule(config, "Restrict the number of return statements in methods.") {

    @Configuration("define the maximum number of return statements allowed per function")
    private val max: Int by config(2)

    @Configuration(
        "Define a list of simple glob patterns for function names to be ignored by this check. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns)."
    )
    private val excludedFunctions: List<Regex> by config(listOf("equals")) { it.map(String::pathGlobToRegex) }

    @Configuration("if labeled return statements should be ignored")
    private val excludeLabeled: Boolean by config(false)

    @Configuration("if labeled return from a lambda should be ignored")
    private val excludeReturnFromLambda: Boolean by config(true)

    @Configuration("if true guard clauses at the beginning of a method should be ignored")
    private val excludeGuardClauses: Boolean by config(false)

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        visitElement(namedFunction)

        val name = namedFunction.name.asString()
        if (excludedFunctions.any { it.matches(name) }) return

        val numberOfReturns = countReturnStatements(namedFunction)
        if (numberOfReturns > max) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "Function $name has $numberOfReturns return statements which exceeds the limit of $max.",
                )
            )
        }
    }

    private fun countReturnStatements(function: FirNamedFunction): Int {
        val tree = lightTree ?: return 0
        val source = function.source ?: return 0
        if (source.kind != KtRealSourceElementKind) return 0
        val funNode = source.lighterASTNode
        val bodyBlock = tree.firstChildOfType(funNode, KtNodeTypes.BLOCK) ?: return 0

        val blockStatements = tree.blockStatements(bodyBlock)
        val statementsToCount = if (excludeGuardClauses) {
            tree.statementsSkippingGuardClauses(blockStatements)
        } else {
            blockStatements
        }

        var count = 0
        for (statement in statementsToCount) {
            count += tree.countReturnsInSubtree(statement, funNode)
        }
        return count
    }

    private fun LightTreeContext.blockStatements(block: LighterASTNode): List<LighterASTNode> =
        children(block).filterNot { child ->
            isWhitespaceOrComment(child) ||
                child.tokenType == KtTokens.LBRACE ||
                child.tokenType == KtTokens.RBRACE ||
                child.tokenType == KtTokens.SEMICOLON
        }

    private fun LightTreeContext.statementsSkippingGuardClauses(
        statements: List<LighterASTNode>,
    ): List<LighterASTNode> {
        val result = mutableListOf<LighterASTNode>()
        var firstNonGuardFound = false
        for (stmt in statements) {
            if (firstNonGuardFound) {
                val _ = result.add(stmt)
            } else {
                val unwrapped = unwrapAnnotatedExpression(stmt)
                if (!isReturnGuardClause(unwrapped) &&
                    !isSuperCall(unwrapped) &&
                    unwrapped.tokenType != KtNodeTypes.PROPERTY
                ) {
                    firstNonGuardFound = true
                    val _ = result.add(stmt)
                }
            }
        }
        return result
    }

    private fun LightTreeContext.unwrapAnnotatedExpression(node: LighterASTNode): LighterASTNode {
        var current = node
        while (current.tokenType == KtNodeTypes.ANNOTATED_EXPRESSION) {
            val next = children(current).lastOrNull { child ->
                !isWhitespaceOrComment(child) &&
                    child.tokenType != KtNodeTypes.ANNOTATION_ENTRY &&
                    child.tokenType != KtNodeTypes.ANNOTATION
            } ?: break
            current = next
        }
        return current
    }

    private fun LightTreeContext.isSuperCall(node: LighterASTNode): Boolean {
        if (node.tokenType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION) return false
        val first = children(node).firstOrNull { !isWhitespaceOrComment(it) }
        return first?.tokenType == KtNodeTypes.SUPER_EXPRESSION
    }

    private fun LightTreeContext.isReturnGuardClause(node: LighterASTNode): Boolean {
        val firstReturn = findFirstReturn(node) ?: return false
        return isIfConditionGuardClause(node, firstReturn) || isElvisOperatorGuardClause(node, firstReturn)
    }

    private fun LightTreeContext.findFirstReturn(root: LighterASTNode): LighterASTNode? {
        var found: LighterASTNode? = null
        walk(root) { current ->
            if (found == null && current.tokenType == KtNodeTypes.RETURN) {
                found = current
            }
        }
        return found
    }

    private fun LightTreeContext.isIfConditionGuardClause(
        node: LighterASTNode,
        descendantReturn: LighterASTNode,
    ): Boolean {
        if (node.tokenType != KtNodeTypes.IF) return false
        if (firstChildOfType(node, KtNodeTypes.ELSE) != null) return false
        val thenNode = firstChildOfType(node, KtNodeTypes.THEN) ?: return false
        val thenExpr = children(thenNode).firstOrNull { !isWhitespaceOrComment(it) } ?: return false
        val lastStmt = if (thenExpr.tokenType == KtNodeTypes.BLOCK) {
            blockStatements(thenExpr).lastOrNull()
        } else {
            thenExpr
        }
        return lastStmt == descendantReturn
    }

    private fun LightTreeContext.isElvisOperatorGuardClause(
        node: LighterASTNode,
        descendantReturn: LighterASTNode,
    ): Boolean {
        var matches = false
        walk(node) { current ->
            if (!matches && current.tokenType == KtNodeTypes.BINARY_EXPRESSION) {
                val parts = children(current).filterNot { isWhitespaceOrComment(it) }
                if (parts.size == 3 &&
                    parts[1].tokenType == KtNodeTypes.OPERATION_REFERENCE &&
                    textOf(parts[1]) == "?:" &&
                    parts[2] == descendantReturn
                ) {
                    matches = true
                }
            }
        }
        return matches
    }

    private fun LightTreeContext.countReturnsInSubtree(root: LighterASTNode, owningFun: LighterASTNode): Int {
        var count = 0
        val stack = ArrayDeque<LighterASTNode>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            if (current.tokenType == KtNodeTypes.FUN && current != owningFun) continue
            if (current.tokenType == KtNodeTypes.RETURN) {
                if (!isExcludedReturn(current, owningFun)) {
                    count++
                }
            }
            val nodeChildren = children(current)
            for (index in nodeChildren.indices.reversed()) {
                stack.addLast(nodeChildren[index])
            }
        }
        return count
    }

    private fun LightTreeContext.isExcludedReturn(returnNode: LighterASTNode, owningFun: LighterASTNode): Boolean {
        val hasLabel = firstChildOfType(returnNode, KtNodeTypes.LABEL_QUALIFIER) != null
        if (!hasLabel) return false
        if (excludeReturnFromLambda && isInsideLambdaBeforeFun(returnNode, owningFun)) return true
        return excludeLabeled
    }

    private fun LightTreeContext.isInsideLambdaBeforeFun(
        returnNode: LighterASTNode,
        owningFun: LighterASTNode,
    ): Boolean {
        var current = parent(returnNode)
        while (current != null && current != owningFun) {
            if (current.tokenType == KtNodeTypes.LAMBDA_EXPRESSION ||
                current.tokenType == KtNodeTypes.FUNCTION_LITERAL
            ) {
                return true
            }
            if (current.tokenType == KtNodeTypes.FUN) return false
            current = parent(current)
        }
        return false
    }
}
