package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isWhitespaceOrComment
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Lambda expressions are very useful in a lot of cases, and they often include very small chunks of
 * code using only one parameter. In this cases Kotlin can supply the implicit `it` parameter
 * to make code more concise. However, when you are dealing with lambdas that contain multiple statements,
 * you might end up with code that is hard to read if you don't specify a readable, descriptive parameter name
 * explicitly.
 *
 * <noncompliant>
 * val digits = 1234.let {
 *     println(it)
 *     listOf(it)
 * }
 *
 * val digits = 1234.let { it ->
 *     println(it)
 *     listOf(it)
 * }
 *
 * val flat = listOf(listOf(1), listOf(2)).mapIndexed { index, it ->
 *     println(it)
 *     it + index
 * }
 * </noncompliant>
 *
 * <compliant>
 * val digits = 1234.let { explicitParameterName ->
 *     println(explicitParameterName)
 *     listOf(explicitParameterName)
 * }
 *
 * val lambda = { item: Int, that: String ->
 *     println(item)
 *     item.toString() + that
 * }
 *
 * val digits = 1234.let { listOf(it) }
 * val digits = 1234.let {
 *     listOf(it)
 * }
 * val digits = 1234.let { it -> listOf(it) }
 * val digits = 1234.let { it ->
 *     listOf(it)
 * }
 * val digits = 1234.let { explicit -> listOf(explicit) }
 * val digits = 1234.let { explicit ->
 *     listOf(explicit)
 * }
 * </compliant>
 */
class MultilineLambdaItParameter(config: Config) :
    Rule(
        config,
        "Multiline lambdas should not use `it` as a parameter name.",
    ) {

    override fun visitAnonymousFunctionExpression(anonymousFunctionExpression: FirAnonymousFunctionExpression) {
        super.visitAnonymousFunctionExpression(anonymousFunctionExpression)

        val function = anonymousFunctionExpression.anonymousFunction
        if (!function.isLambda) return

        val tree = lightTree ?: return
        val source = anonymousFunctionExpression.source ?: return
        val functionLiteral = findFunctionLiteral(tree, source.lighterASTNode) ?: return
        if (!isMultiline(tree, functionLiteral)) return

        val hasExplicitParameters = tree.firstChildOfType(functionLiteral, KtTokens.ARROW) != null
        if (hasExplicitParameters) {
            if (function.valueParameters.any { it.name.asString() == IT_PARAMETER_NAME }) {
                report(
                    Finding(
                        Entity.from(anonymousFunctionExpression, fileContext),
                        "The parameter name in a multiline lambda should not be an explicit `it`. " +
                            "Consider giving your parameter a readable and descriptive name.",
                    ),
                )
            }
        } else {
            val implicitParam = function.valueParameters.singleOrNull() ?: return
            val body = function.body ?: return
            if (referencesParameter(body, implicitParam.symbol)) {
                report(
                    Finding(
                        Entity.from(anonymousFunctionExpression, fileContext),
                        "The implicit `it` should not be used in a multiline lambda. " +
                            "Consider giving your parameter a readable and descriptive name.",
                    ),
                )
            }
        }
    }

    private fun findFunctionLiteral(tree: LightTreeContext, node: LighterASTNode): LighterASTNode? =
        if (node.tokenType == KtNodeTypes.FUNCTION_LITERAL) {
            node
        } else {
            tree.firstChildOfType(node, KtNodeTypes.FUNCTION_LITERAL)
        }

    private fun isMultiline(tree: LightTreeContext, functionLiteral: LighterASTNode): Boolean {
        val block = tree.firstChildOfType(functionLiteral, KtNodeTypes.BLOCK) ?: return false
        val statements = tree.children(block).filter { child ->
            !tree.isWhitespaceOrComment(child) && child.tokenType != KtTokens.SEMICOLON
        }
        return when (statements.size) {
            0 -> false
            1 -> tree.textOf(statements.single()).contains('\n')
            else -> true
        }
    }

    private fun referencesParameter(body: FirBlock, target: FirValueParameterSymbol): Boolean {
        var found = false
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (found) return
                    if (element is FirQualifiedAccessExpression && element.resolvedCallableSymbol() == target) {
                        found = true
                        return
                    }
                    element.acceptChildren(this)
                }
            },
        )
        return found
    }

    companion object {
        private const val IT_PARAMETER_NAME = "it"
    }
}
