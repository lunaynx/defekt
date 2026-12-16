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
 * a?.let { it -> it.plus(1) }
 * foo.flatMapObservable { it -> Observable.fromIterable(it) }
 * listOfPairs.map(::second).forEach { it ->
 *     it.execute()
 * }
 * </noncompliant>
 *
 * <compliant>
 * a?.let { it.plus(1) } // Much better to use implicit it
 * a?.let { value: Int -> value.plus(1) } // Better as states the type more clearly
 * foo.flatMapObservable(Observable::fromIterable) // Here we can have a method reference
 *
 * // For multiline blocks it is usually better come up with a clear and more meaningful name
 * listOfPairs.map(::second).forEach { apiRequest ->
 *     apiRequest.execute()
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class ExplicitItLambdaParameter(config: Config) :
    Rule(config, "Declaring lambda parameters as `it` is redundant.") {

    override fun visit(root: FirFile) {
        val tree = lightTree ?: return
        tree.walk { node ->
            if (node.tokenType == KtNodeTypes.LAMBDA_EXPRESSION) {
                val functionLiteral = tree.firstChildOfType(node, KtNodeTypes.FUNCTION_LITERAL) ?: return@walk
                val paramList = tree.firstChildOfType(functionLiteral, KtNodeTypes.VALUE_PARAMETER_LIST) ?: return@walk
                val singleParam = tree.childrenOfType(paramList, KtNodeTypes.VALUE_PARAMETER).singleOrNull()
                    ?: return@walk
                val identifier = tree.firstChildOfType(singleParam, KtTokens.IDENTIFIER) ?: return@walk
                if (tree.textOf(identifier) == "it") {
                    val hasExplicitType = tree.firstChildOfType(singleParam, KtNodeTypes.TYPE_REFERENCE) != null
                    val message = if (!hasExplicitType) {
                        "This explicit usage of `it` as the lambda parameter name can be omitted."
                    } else {
                        "`it` should not be used as name for a lambda parameter."
                    }
                    report(Finding(Entity.from(node, fileContext), message))
                }
            }
        }
    }
}
