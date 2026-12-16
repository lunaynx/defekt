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
 * This rule detects `when` statements which do not comply with the specified policy.
 * Keeping braces consistent will improve readability and avoid possible errors.
 *
 * Single-line `when` statement is:
 * a `when` where each of the branches are single-line (has no line breaks `\n`).
 *
 * Multi-line `when` statement is:
 * a `when` where at least one of the branches is multi-line (has a break line `\n`).
 *
 * Available options are:
 * - `never`: forces no braces on any branch.
 * _Tip_: this is very strict, it will force a simple expression, like a single function call / expression.
 * Extracting a function for "complex" logic is one way to adhere to this policy.
 * - `necessary`: forces no braces on any branch except where necessary for multi-statement branches.
 * - `consistent`: ensures that braces are consistent within `when` statement.
 * If there are braces on one of the branches, all branches should have it.
 * - `always`: forces braces on all branches.
 *
 * <noncompliant>
 * // singleLine = 'never'
 * when (a) {
 *     1 -> { f1() } // Not allowed.
 *     2 -> f2()
 * }
 * // multiLine = 'never'
 * when (a) {
 *     1 -> { // Not allowed.
 *         f1()
 *     }
 *     2 -> f2()
 * }
 * // singleLine = 'necessary'
 * when (a) {
 *     1 -> { f1() } // Unnecessary braces.
 *     2 -> f2()
 * }
 * // multiLine = 'necessary'
 * when (a) {
 *     1 -> { // Unnecessary braces.
 *         f1()
 *     }
 *     2 -> f2()
 * }
 *
 * // singleLine = 'consistent'
 * when (a) {
 *     1 -> { f1() }
 *     2 -> f2()
 * }
 * // multiLine = 'consistent'
 * when (a) {
 *     1 ->
 *         f1() // Missing braces.
 *     2 -> {
 *         f2()
 *         f3()
 *     }
 * }
 *
 * // singleLine = 'always'
 * when (a) {
 *     1 -> { f1() }
 *     2 -> f2() // Missing braces.
 * }
 * // multiLine = 'always'
 * when (a) {
 *     1 ->
 *         f1() // Missing braces.
 *     2 -> {
 *         f2()
 *         f3()
 *     }
 * }
 *
 * </noncompliant>
 *
 * <compliant>
 * // singleLine = 'never'
 * when (a) {
 *     1 -> f1()
 *     2 -> f2()
 * }
 * // multiLine = 'never'
 * when (a) {
 *     1 ->
 *         f1()
 *     2 -> f2()
 * }
 * // singleLine = 'necessary'
 * when (a) {
 *     1 -> f1()
 *     2 -> { f2(); f3() } // Necessary braces because of multiple statements.
 * }
 * // multiLine = 'necessary'
 * when (a) {
 *     1 ->
 *         f1()
 *     2 -> { // Necessary braces because of multiple statements.
 *         f2()
 *         f3()
 *     }
 * }
 *
 * // singleLine = 'consistent'
 * when (a) {
 *     1 -> { f1() }
 *     2 -> { f2() }
 * }
 * when (a) {
 *     1 -> f1()
 *     2 -> f2()
 * }
 * // multiLine = 'consistent'
 * when (a) {
 *     1 -> {
 *         f1()
 *     }
 *     2 -> {
 *         f2()
 *         f3()
 *     }
 * }
 *
 * // singleLine = 'always'
 * when (a) {
 *     1 -> { f1() }
 *     2 -> { f2() }
 * }
 * // multiLine = 'always'
 * when (a) {
 *     1 -> {
 *         f1()
 *     }
 *     2 -> {
 *         f2()
 *         f3()
 *     }
 * }
 *
 * </compliant>
 */
class BracesOnWhenStatements(config: Config) : Rule(config, "Braces do not comply with the specified policy") {

    @Configuration("single-line braces policy")
    private val singleLine: BracePolicy by config("necessary") { BracePolicy.getValue(it) }

    @Configuration("multi-line braces policy")
    private val multiLine: BracePolicy by config("consistent") { BracePolicy.getValue(it) }

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.WHEN) {
                val entries = tree.childrenOfType(node, KtNodeTypes.WHEN_ENTRY)
                validate(tree, node, entries, policy(tree, entries))
            }
        }
    }

    private fun validate(
        tree: LightTreeContext,
        whenNode: LighterASTNode,
        branches: List<LighterASTNode>,
        policy: BracePolicy,
    ) {
        val violators = when (policy) {
            BracePolicy.Always ->
                branches.filter { hasNoBraces(tree, it) }

            BracePolicy.Necessary ->
                branches.filter { !isMultiStatement(tree, it) && hasUnnecessaryBraces(tree, it) }

            BracePolicy.Never ->
                branches.filter { hasUnnecessaryBraces(tree, it) }

            BracePolicy.Consistent -> {
                val braces = branches.count { hasUnnecessaryBraces(tree, it) }
                val noBraces = branches.count { hasNoBraces(tree, it) }
                if (braces != 0 && noBraces != 0) {
                    branches.take(1)
                } else {
                    emptyList()
                }
            }
        }
        violators.forEach { reportEntry(tree, whenNode, it, policy) }
    }

    private fun branchExpression(tree: LightTreeContext, entry: LighterASTNode): LighterASTNode? =
        tree.children(entry)
            .dropWhile { it.tokenType != KtTokens.ARROW }
            .drop(1)
            .firstOrNull { !tree.isWhitespaceOrComment(it) }

    private fun blockStatements(tree: LightTreeContext, block: LighterASTNode): List<LighterASTNode> =
        tree.children(block).filter { child ->
            !tree.isWhitespaceOrComment(child) &&
                child.tokenType != KtTokens.LBRACE &&
                child.tokenType != KtTokens.RBRACE &&
                child.tokenType != KtTokens.SEMICOLON
        }

    private fun hasNoBraces(tree: LightTreeContext, entry: LighterASTNode): Boolean =
        branchExpression(tree, entry)?.tokenType != KtNodeTypes.BLOCK

    private fun hasUnnecessaryBraces(tree: LightTreeContext, entry: LighterASTNode): Boolean {
        val expression = branchExpression(tree, entry)
        if (expression == null || expression.tokenType != KtNodeTypes.BLOCK) return false

        val statements = blockStatements(tree, expression)
        if (statements.isEmpty()) return false

        val single = statements.singleOrNull()
        if (single?.tokenType != KtNodeTypes.LAMBDA_EXPRESSION) return true

        val functionLiteral = tree.firstChildOfType(single, KtNodeTypes.FUNCTION_LITERAL) ?: return true
        return tree.firstChildOfType(functionLiteral, KtTokens.ARROW) != null
    }

    private fun isMultiStatement(tree: LightTreeContext, entry: LighterASTNode): Boolean {
        val expression = branchExpression(tree, entry) ?: return false
        return expression.tokenType == KtNodeTypes.BLOCK && blockStatements(tree, expression).size > 1
    }

    private fun policy(tree: LightTreeContext, entries: List<LighterASTNode>): BracePolicy {
        val isMultiLine = entries.any { branch ->
            requireNotNull(tree.firstChildOfType(branch, KtTokens.ARROW)) {
                "When branch ${tree.textOf(branch)} has no arrow!"
            }
            tree.children(branch)
                .dropWhile { it.tokenType != KtTokens.ARROW }
                .drop(1)
                .any { '\n' in tree.textOf(it) }
        }
        return if (isMultiLine) multiLine else singleLine
    }

    private fun reportEntry(
        tree: LightTreeContext,
        whenNode: LighterASTNode,
        violator: LighterASTNode,
        policy: BracePolicy,
    ) {
        val reported = when (policy) {
            BracePolicy.Consistent ->
                requireNotNull(tree.firstChildOfType(whenNode, KtTokens.WHEN_KEYWORD)) {
                    "When expression ${tree.textOf(whenNode)} has no when keyword!"
                }

            BracePolicy.Always,
            BracePolicy.Necessary,
            BracePolicy.Never,
            -> requireNotNull(tree.firstChildOfType(violator, KtTokens.ARROW)) {
                "When branch ${tree.textOf(violator)} has no arrow!"
            }
        }
        report(Finding(Entity.from(reported, fileContext), policy.message))
    }

    /**
     * Policy controlling whether braces are required, forbidden, or must be consistent on `when` branches.
     */
    enum class BracePolicy(val config: String, val message: String) {
        Always("always", "Missing braces on this branch, add them."),
        Consistent("consistent", "Inconsistent braces, make sure all branches either have or don't have braces."),
        Necessary("necessary", "Extra braces exist on this branch, remove them."),
        Never("never", "Extra braces exist on this branch, remove them."),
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
