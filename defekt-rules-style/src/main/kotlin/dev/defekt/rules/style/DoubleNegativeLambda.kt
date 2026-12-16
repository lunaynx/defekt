package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.com.intellij.psi.tree.TokenSet
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Detects negation in lambda blocks where the function name is also in the negative (like `takeUnless`).
 * A double negative is harder to read than a positive. In particular, if there are multiple conditions with `&&` etc. inside
 * the lambda, then the reader may need to unpack these using DeMorgan's laws. Consider rewriting the lambda to use a positive version
 * of the function (like `takeIf`).
 *
 * <noncompliant>
 * fun Int.evenOrNull() = takeUnless { it % 2 != 0 }
 * </noncompliant>
 * <compliant>
 * fun Int.evenOrNull() = takeIf { it % 2 == 0 }
 * </compliant>
 */
class DoubleNegativeLambda(config: Config) :
    Rule(
        config,
        "Double negative from a function name expressed in the negative (like `takeUnless`) with a lambda block " +
            "that also contains negation. This is more readable when rewritten using a positive form of the function " +
            "(like `takeIf`).",
    ) {

    private val splitCamelCaseRegex = "(?<=[a-z])(?=[A-Z])".toRegex()

    @Configuration(
        "Function names expressed in the negative that can form double negatives with their lambda blocks. " +
            "These are grouped together with a recommendation to use a positive counterpart, or `null` if this is " +
            "unknown.",
    )
    private val negativeFunctions: List<NegativeFunction> by config(
        valuesWithReason(
            "takeUnless" to "Use `takeIf` instead.",
            "none" to "Use `all` instead.",
        ),
    ) { list ->
        list.map { NegativeFunction(simpleName = it.value, recommendation = it.reason) }
    }

    @Configuration(
        "Function name parts to look for in the lambda block when deciding " +
            "if the lambda contains a negative.",
    )
    private val negativeFunctionNameParts: Set<String> by config(listOf("not", "non")) { it.toSet() }

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.CALL_EXPRESSION) {
                checkCallExpression(tree, node)
            }
        }
    }

    private fun checkCallExpression(tree: LightTreeContext, callNode: LighterASTNode) {
        val calleeNode = tree.firstChildOfType(callNode, KtNodeTypes.REFERENCE_EXPRESSION) ?: return
        val calleeName = tree.textOf(calleeNode)
        val negativeFunction = negativeFunctions.firstOrNull { it.simpleName == calleeName } ?: return
        val lambdaArgument = tree.firstChildOfType(callNode, KtNodeTypes.LAMBDA_ARGUMENT) ?: return

        val forbiddenTexts = mutableListOf<String>()
        tree.walk(lambdaArgument) { descendant ->
            if (descendant === lambdaArgument) return@walk
            if (isForbiddenNegation(tree, descendant)) {
                forbiddenTexts.add(tree.textOf(descendant))
            }
        }

        if (forbiddenTexts.isNotEmpty()) {
            report(
                Finding(
                    Entity.from(callNode, fileContext),
                    formatMessage(forbiddenTexts, negativeFunction),
                ),
            )
        }
    }

    private fun isForbiddenNegation(tree: LightTreeContext, node: LighterASTNode): Boolean =
        when (node.tokenType) {
            KtNodeTypes.OPERATION_REFERENCE -> tree.firstChildOfType(node, NEGATION_TOKENS) != null

            KtNodeTypes.CALL_EXPRESSION -> {
                val text = tree.textOf(node)
                text == "not()" ||
                    text.split(splitCamelCaseRegex).map { it.lowercase() }.any { it in negativeFunctionNameParts }
            }

            else -> false
        }

    private fun formatMessage(forbiddenTexts: List<String>, negativeFunction: NegativeFunction): String =
        buildString {
            append("Double negative through using ${forbiddenTexts.joinToString { "`$it`" }} inside a ")
            append("`${negativeFunction.simpleName}` lambda. ")
            if (negativeFunction.recommendation != null) {
                append(negativeFunction.recommendation)
            } else {
                append("Rewrite in the positive.")
            }
        }

    /**
     * A function that can form a double negative with its lambda.
     */
    private data class NegativeFunction(val simpleName: String, val recommendation: String?)

    companion object {
        const val NEGATIVE_FUNCTIONS = "negativeFunctions"
        const val NEGATIVE_FUNCTION_NAME_PARTS = "negativeFunctionNameParts"

        private val NEGATION_TOKENS = TokenSet.create(
            KtTokens.EXCL,
            KtTokens.EXCLEQ,
            KtTokens.EXCLEQEQEQ,
            KtTokens.NOT_IN,
            KtTokens.NOT_IS,
        )
    }
}
