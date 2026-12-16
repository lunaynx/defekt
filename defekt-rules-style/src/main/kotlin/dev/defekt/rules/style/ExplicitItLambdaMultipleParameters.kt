package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Lambda expressions are one of the core features of the language. They often include very small chunks of
 * code using only one parameter. In this cases Kotlin can supply the implicit `it` parameter
 * to make code more concise. It fits most use cases, but when faced larger or nested chunks of code,
 * you might want to add an explicit name for the parameter. Naming it just `it` is meaningless and only
 * makes your code misleading, especially when dealing with nested functions.
 *
 * <noncompliant>
 * collection.zipWithNext { it, next -> Pair(it, next) }
 * </noncompliant>
 *
 * <compliant>
 * // Lambdas with multiple parameter should be named clearly, using it for one of them can be confusing
 * collection.zipWithNext { prev, next ->
 *     Pair(prev, next)
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class ExplicitItLambdaMultipleParameters(config: Config) :
    Rule(config, "Declaring lambda parameters as `it` is inappropriate.") {

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.LAMBDA_EXPRESSION) {
                val functionLiteral = tree.firstChildOfType(node, KtNodeTypes.FUNCTION_LITERAL) ?: return@walk
                val paramList = tree.firstChildOfType(functionLiteral, KtNodeTypes.VALUE_PARAMETER_LIST) ?: return@walk
                val params = tree.childrenOfType(paramList, KtNodeTypes.VALUE_PARAMETER)
                if (params.size > 1) {
                    val hasItParameter = params.any { param ->
                        val identifier = tree.firstChildOfType(param, KtTokens.IDENTIFIER)
                        identifier != null && tree.textOf(identifier) == "it"
                    }
                    if (hasItParameter) {
                        report(
                            Finding(
                                Entity.from(node, fileContext),
                                "`it` should not be used as name for a lambda parameter.",
                            ),
                        )
                    }
                }
            }
        }
    }
}
