package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirPropertyAccessor
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Functions which only contain a `return` statement can be collapsed to an expression body. This shortens and
 * cleans up the code.
 *
 * <noncompliant>
 * fun stuff(): Int {
 *     return 5
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun stuff() = 5
 *
 * fun stuff() {
 *     return
 *         moreStuff()
 *             .getStuff()
 *             .stuffStuff()
 * }
 * </compliant>
 */
class ExpressionBodySyntax(config: Config) :
    Rule(
        config,
        "Functions with exact one statement, the return statement, can be rewritten with ExpressionBodySyntax.",
    ) {

    @Configuration("include return statements with line wraps in it")
    private val includeLineWrapping: Boolean by config(false)

    override fun visitPropertyAccessor(propertyAccessor: FirPropertyAccessor) {
        super.visitPropertyAccessor(propertyAccessor)
        propertyAccessor.checkForExpressionBodySyntax()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)
        namedFunction.checkForExpressionBodySyntax()
    }

    private fun FirFunction.checkForExpressionBodySyntax() {
        if (origin != FirDeclarationOrigin.Source || source?.kind !is KtRealSourceElementKind) return
        val body = body ?: return
        val bodySource = body.source ?: return
        if (bodySource.kind !is KtRealSourceElementKind || bodySource.elementType != KtNodeTypes.BLOCK) return

        val stmt = body.statements.singleOrNull() as? FirReturnExpression ?: return
        val stmtSource = stmt.source ?: return
        if (stmtSource.kind !is KtRealSourceElementKind || stmtSource.elementType != KtNodeTypes.RETURN) return

        val tree = lightTree ?: return
        val returnNode = stmtSource.lighterASTNode
        if (containsReturnStmtsInNullableArguments(tree, returnNode) || containsReturnInWhenExpressions(tree, returnNode)) {
            return
        }

        if (includeLineWrapping || !isLineWrapped(tree, returnNode)) {
            report(Finding(Entity.from(stmt, fileContext), description))
        }
    }

    private fun containsReturnInWhenExpressions(tree: LightTreeContext, returnNode: LighterASTNode): Boolean {
        var found = false
        tree.walk(returnNode) { current ->
            if (!found && current !== returnNode && current.tokenType == KtNodeTypes.RETURN) {
                if (tree.parent(current)?.tokenType == KtNodeTypes.WHEN_ENTRY) {
                    found = true
                }
            }
        }
        return found
    }

    private fun containsReturnStmtsInNullableArguments(tree: LightTreeContext, returnNode: LighterASTNode): Boolean {
        var found = false
        tree.walk(returnNode) { current ->
            if (!found && current !== returnNode && current.tokenType == KtNodeTypes.RETURN) {
                val parent = tree.parent(current)
                if (parent?.tokenType == KtNodeTypes.BINARY_EXPRESSION) {
                    val opRef = tree.firstChildOfType(parent, KtNodeTypes.OPERATION_REFERENCE)
                    if (opRef != null && tree.firstChildOfType(opRef, KtTokens.ELVIS) != null) {
                        found = true
                    }
                }
            }
        }
        return found
    }

    private fun isLineWrapped(tree: LightTreeContext, returnNode: LighterASTNode): Boolean =
        '\n' in tree.textOf(returnNode)
}
