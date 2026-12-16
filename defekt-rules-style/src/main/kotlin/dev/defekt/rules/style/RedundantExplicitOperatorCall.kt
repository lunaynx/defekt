package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isWhitespaceOrComment
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.utils.isOperator
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * Reports explicit calls of an `operator fun` where its operator form can be used instead.
 * See [Operator overloading](https://kotlinlang.org/docs/operator-overloading.html).
 *
 * The functions that are reported are configurable with `operators`. The supported operators are
 * `not`, `unaryPlus`, `unaryMinus`, `plus`, `minus`, `times`, `div` and `rem`.
 * The `get` and `set` functions are covered by the [ExplicitCollectionElementAccessMethod] rule.
 *
 * The rule does not report:
 * - safe calls (`a?.not()`), as an operator can't be called on a nullable type,
 * - calls with an implicit receiver (`with(a) { not() }`),
 * - calls on `super` (`super.plus(other)`), as the operator syntax can't be used on `super`,
 * - calls that are followed by another call in a call chain (`a.plus(b).forEach { }`),
 * - calls of functions that are not marked as `operator`.
 *
 * <noncompliant>
 * val isEnabled = true
 * if (isEnabled.not()) { }
 * val sum = 1.plus(2)
 * </noncompliant>
 *
 * <compliant>
 * val isEnabled = true
 * if (!isEnabled) { }
 * val sum = 1 + 2
 * </compliant>
 */
class RedundantExplicitOperatorCall(config: Config) :
    Rule(
        config,
        "Explicit call of an operator function can be replaced with its operator form.",
    ) {

    @Configuration(
        "operator functions whose explicit call is reported. " +
            "Supported values: `not`, `unaryPlus`, `unaryMinus`, `plus`, `minus`, `times`, `div`, `rem`."
    )
    private val operators: Set<String> by config(
        listOf("not", "unaryPlus", "unaryMinus", "plus", "minus", "times", "div", "rem")
    ) { it.toSet() }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        visitElement(functionCall)
        if (functionCall.origin != FirFunctionCallOrigin.Regular) return
        val source = functionCall.source ?: return
        if (source.kind != KtRealSourceElementKind) return
        val tree = lightTree ?: return

        val node = source.lighterASTNode
        val dotQualified = when (node.tokenType) {
            KtNodeTypes.DOT_QUALIFIED_EXPRESSION -> node
            KtNodeTypes.CALL_EXPRESSION -> tree.parent(node)?.takeIf {
                it.tokenType == KtNodeTypes.DOT_QUALIFIED_EXPRESSION
            } ?: return
            else -> return
        }
        val dotChildren = tree.children(dotQualified).filterNot { tree.isWhitespaceOrComment(it) }
        if (dotChildren.size < 3) return
        val callNode = dotChildren.last()
        if (callNode.tokenType != KtNodeTypes.CALL_EXPRESSION) return
        if (node.tokenType == KtNodeTypes.CALL_EXPRESSION && callNode != node) return

        val receiverNode = dotChildren.first()
        if (receiverNode.tokenType == KtNodeTypes.SUPER_EXPRESSION) return
        if (tree.isFollowedByAnotherCall(dotQualified)) return

        val calleeNode = tree.firstChildOfType(callNode, KtNodeTypes.REFERENCE_EXPRESSION) ?: return
        val name = tree.textOf(calleeNode)
        val operator = SUPPORTED_OPERATORS[name] ?: return
        if (name !in operators) return
        if (!tree.hasPlainArguments(callNode, operator.argumentCount)) return

        val functionSymbol = functionCall.calleeSymbol() as? FirNamedFunctionSymbol ?: return
        // calling a property (`val plus: (Int) -> Int`) resolves to `invoke`, not `name`
        if (functionSymbol.isOperator &&
            functionSymbol.name.asString() == name &&
            functionSymbol.valueParameterSymbols.size == operator.argumentCount
        ) {
            report(
                dotQualified,
                "Explicit call of the operator function `$name` can be replaced with `${operator.symbol}`.",
            )
        }
    }

    private fun LightTreeContext.hasPlainArguments(callNode: LighterASTNode, expectedCount: Int): Boolean {
        if (firstChildOfType(callNode, KtNodeTypes.LAMBDA_ARGUMENT) != null) return false
        if (firstChildOfType(callNode, KtNodeTypes.TYPE_ARGUMENT_LIST) != null) return false
        val valueArgList = firstChildOfType(callNode, KtNodeTypes.VALUE_ARGUMENT_LIST) ?: return false
        val args = childrenOfType(valueArgList, KtNodeTypes.VALUE_ARGUMENT)
        if (args.size != expectedCount) return false
        return args.none { arg ->
            firstChildOfType(arg, KtNodeTypes.VALUE_ARGUMENT_NAME) != null ||
                firstChildOfType(arg, KtTokens.MUL) != null
        }
    }

    // `a.plus(b).forEach { }` is common in functional style code, where operator form needs parentheses
    private fun LightTreeContext.isFollowedByAnotherCall(dotQualified: LighterASTNode): Boolean {
        val parent = parent(dotQualified) ?: return false
        if (parent.tokenType != KtNodeTypes.DOT_QUALIFIED_EXPRESSION &&
            parent.tokenType != KtNodeTypes.SAFE_ACCESS_EXPRESSION
        ) {
            return false
        }
        val firstNonWs = children(parent).firstOrNull { !isWhitespaceOrComment(it) }
        return firstNonWs == dotQualified
    }

    private data class SupportedOperator(val symbol: String, val argumentCount: Int)

    private companion object {
        val SUPPORTED_OPERATORS = mapOf(
            "not" to SupportedOperator("!", 0),
            "unaryPlus" to SupportedOperator("+", 0),
            "unaryMinus" to SupportedOperator("-", 0),
            "plus" to SupportedOperator("+", 1),
            "minus" to SupportedOperator("-", 1),
            "times" to SupportedOperator("*", 1),
            "div" to SupportedOperator("/", 1),
            "rem" to SupportedOperator("%", 1),
        )
    }
}
