package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * This rule detects `if` statements which do not comply with the specified rules.
 * Keeping braces consistent will improve readability and avoid possible errors.
 *
 * The available options are:
 * - `always`: forces braces on all `if` and `else` branches in the whole codebase.
 * - `consistent`: ensures that braces are consistent within each `if`-`else if`-`else` chain.
 * If there's a brace on one of the branches, all branches should have it.
 * - `necessary`: forces no braces on any `if` and `else` branches in the whole codebase
 * except where necessary for multi-statement branches.
 * - `never`: forces no braces on any `if` and `else` branches in the whole codebase.
 *
 * Single-line if-statement has no line break (\n):
 * ```kotlin
 * if (a) b else c
 * ```
 * Multi-line if-statement has at least one line break (\n):
 * ```kotlin
 * if (a) b
 * else c
 * ```
 *
 * <noncompliant>
 * // singleLine = 'never'
 * if (a) { b } else { c }
 *
 * if (a) { b } else c
 *
 * if (a) b else { c; d }
 *
 * // multiLine = 'never'
 * if (a) {
 *     b
 * } else {
 *     c
 * }
 *
 * // singleLine = 'always'
 * if (a) b else c
 *
 * if (a) { b } else c
 *
 * // multiLine = 'always'
 * if (a) {
 *     b
 * } else
 *     c
 *
 * // singleLine = 'consistent'
 * if (a) b else { c }
 * if (a) b else if (c) d else { e }
 *
 * // multiLine = 'consistent'
 * if (a)
 *     b
 * else {
 *     c
 * }
 *
 * // singleLine = 'necessary'
 * if (a) { b } else { c; d }
 *
 * // multiLine = 'necessary'
 * if (a) {
 *     b
 *     c
 * } else if (d) {
 *     e
 * } else {
 *     f
 * }
 * </noncompliant>
 *
 * <compliant>
 * // singleLine = 'never'
 * if (a) b else c
 *
 * // multiLine = 'never'
 * if (a)
 *     b
 * else
 *     c
 *
 * // singleLine = 'always'
 * if (a) { b } else { c }
 *
 * if (a) { b } else if (c) { d }
 *
 * // multiLine = 'always'
 * if (a) {
 *     b
 * } else {
 *     c
 * }
 *
 * if (a) {
 *     b
 * } else if (c) {
 *     d
 * }
 *
 * // singleLine = 'consistent'
 * if (a) b else c
 *
 * if (a) { b } else { c }
 *
 * if (a) { b } else { c; d }
 *
 * // multiLine = 'consistent'
 * if (a) {
 *     b
 * } else {
 *     c
 * }
 *
 * if (a) b
 * else c
 *
 * // singleLine = 'necessary'
 * if (a) b else { c; d }
 *
 * // multiLine = 'necessary'
 * if (a) {
 *     b
 *     c
 * } else if (d)
 *     e
 * else
 *     f
 * </compliant>
 */
class BracesOnIfStatements(config: Config) : Rule(config, "Braces do not comply with the specified policy") {

    @Configuration("single-line braces policy")
    private val singleLine: BracePolicy by config("never") { BracePolicy.getValue(it) }

    @Configuration("multi-line braces policy")
    private val multiLine: BracePolicy by config("always") { BracePolicy.getValue(it) }

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.IF) {
                checkIfExpression(tree, node)
            }
        }
    }

    private fun checkIfExpression(tree: LightTreeContext, expression: LighterASTNode) {
        // ignore else-if branches because they are validated as part of the leading if chain
        val parent = tree.parent(expression)
        if (parent?.tokenType == KtNodeTypes.ELSE && tree.parent(parent)?.tokenType == KtNodeTypes.IF) {
            return
        }

        val branches = walkBranches(tree, expression)
        validate(tree, branches, policy(tree, expression))
    }

    private fun walkBranches(tree: LightTreeContext, expression: LighterASTNode): List<IfBranch> {
        val list = mutableListOf<IfBranch>()
        var current: LighterASTNode? = expression
        while (current != null && current.tokenType == KtNodeTypes.IF) {
            val ifKeyword = tree.firstChildOfType(current, KtTokens.IF_KEYWORD)
            val thenExpr = tree.firstChildOfType(current, KtNodeTypes.THEN)
                ?.let { firstExpressionChild(tree, it) }
            if (thenExpr != null) {
                list.add(IfBranch(keyword = ifKeyword ?: thenExpr, body = thenExpr))
            }

            val elseKeyword = tree.firstChildOfType(current, KtTokens.ELSE_KEYWORD)
            val elseExpr = tree.firstChildOfType(current, KtNodeTypes.ELSE)
                ?.let { firstExpressionChild(tree, it) }
            if (elseExpr != null && isReportableElseBranch(elseExpr)) {
                list.add(IfBranch(keyword = elseKeyword ?: elseExpr, body = elseExpr))
            }
            current = elseExpr
        }
        return list
    }

    private fun isReportableElseBranch(elseExpr: LighterASTNode): Boolean =
        elseExpr.tokenType != KtNodeTypes.IF &&
            elseExpr.tokenType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION &&
            elseExpr.tokenType != KtNodeTypes.SAFE_ACCESS_EXPRESSION &&
            elseExpr.tokenType != KtNodeTypes.BINARY_EXPRESSION

    private fun validate(tree: LightTreeContext, list: List<IfBranch>, policy: BracePolicy) {
        val violators = when (policy) {
            BracePolicy.Always ->
                list.filter { !hasBraces(it.body) }

            BracePolicy.Necessary ->
                list.filter { !isMultiStatement(tree, it.body) && hasBraces(it.body) }

            BracePolicy.Never ->
                list.filter { hasBraces(it.body) }

            BracePolicy.Consistent -> {
                val braces = list.count { hasBraces(it.body) }
                val noBraces = list.count { !hasBraces(it.body) }
                if (braces != 0 && noBraces != 0) {
                    list.take(1)
                } else {
                    emptyList()
                }
            }
        }
        violators.forEach { reportBranch(it, policy) }
    }

    private fun reportBranch(violator: IfBranch, policy: BracePolicy) {
        val message = when (policy) {
            BracePolicy.Always -> "Missing braces on this branch, add them."
            BracePolicy.Consistent -> "Inconsistent braces, make sure all branches either have or don't have braces."
            BracePolicy.Necessary -> "Extra braces exist on this branch, remove them (ignore multi-statement)."
            BracePolicy.Never -> "Extra braces exist on this branch, remove them."
        }
        report(Finding(Entity.from(violator.keyword, fileContext), message))
    }

    private fun firstExpressionChild(tree: LightTreeContext, container: LighterASTNode): LighterASTNode? =
        tree.children(container).firstOrNull { !tree.isWhitespaceOrComment(it) }

    private fun isMultiStatement(tree: LightTreeContext, expression: LighterASTNode): Boolean {
        if (expression.tokenType != KtNodeTypes.BLOCK) return false
        val statementCount = tree.children(expression).count { child ->
            !tree.isWhitespaceOrComment(child) &&
                child.tokenType != KtTokens.LBRACE &&
                child.tokenType != KtTokens.RBRACE &&
                child.tokenType != KtTokens.SEMICOLON
        }
        return statementCount > 1
    }

    private fun policy(tree: LightTreeContext, expression: LighterASTNode): BracePolicy =
        if ('\n' in tree.textOf(expression)) multiLine else singleLine

    private fun hasBraces(expression: LighterASTNode): Boolean = expression.tokenType == KtNodeTypes.BLOCK

    private data class IfBranch(val keyword: LighterASTNode, val body: LighterASTNode)

    /**
     * Policy controlling whether braces are required, forbidden, or must be consistent on `if` branches.
     */
    enum class BracePolicy(val config: String) {
        Always("always"),
        Consistent("consistent"),
        Necessary("necessary"),
        Never("never"),
        ;

        companion object {
            /**
             * Parses a configuration string [arg] into a [BracePolicy].
             */
            fun getValue(arg: String): BracePolicy =
                entries.singleOrNull { it.config == arg }
                    ?: error("Unknown value $arg, allowed values are: ${entries.joinToString("|")}")
        }
    }
}
