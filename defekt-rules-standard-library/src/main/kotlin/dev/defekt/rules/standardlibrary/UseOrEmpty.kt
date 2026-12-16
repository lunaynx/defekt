package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isMarkedNullable
import dev.defekt.fir.utils.isStringLiteral
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.literalValueOrNull
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.utils.isOperator
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCallOrigin
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.typeContext
import org.jetbrains.kotlin.fir.types.withNullability
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * This rule detects `?: emptyList()` that can be replaced with `orEmpty()` call.
 *
 * <noncompliant>
 * fun test(x: List<Int>?, s: String?) {
 *     val a = x ?: emptyList()
 *     val b = s ?: ""
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun test(x: List<Int>?, s: String?) {
 *     val a = x.orEmpty()
 *     val b = s.orEmpty()
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UseOrEmpty(config: Config) :
    Rule(
        config,
        "Use `orEmpty()` call instead of `?:` with empty collection factory methods",
    ) {

    override fun visitElvisExpression(elvisExpression: FirElvisExpression) {
        super.visitElvisExpression(elvisExpression)

        val left = elvisExpression.lhs
        val right = elvisExpression.rhs
        if (!right.isEmptyElement()) return

        val leftType = left.resolvedType
        if (!leftType.isMarkedNullable) return

        val unwrappedLeft = left.unwrapSmartcastExpression()
        if (unwrappedLeft is FirFunctionCall && unwrappedLeft.origin == FirFunctionCallOrigin.Operator) {
            val callee = unwrappedLeft.calleeSymbol() as? FirNamedFunctionSymbol
            if (callee != null && callee.isOperator && callee.typeParameterSymbols.isNotEmpty()) return
        }

        val rightClassId = right.resolvedType.classId ?: return
        val nonNullLeftType = leftType.withNullability(false, session.typeContext)
        if (!nonNullLeftType.isSubtypeOf(rightClassId, session)) return

        val rightText = sourceText(right) ?: return
        val message = "This '?: $rightText' can be replaced with 'orEmpty()' call"
        report(elvisExpression, message)
    }

    private fun FirExpression.isEmptyElement(): Boolean =
        when {
            this is FirFunctionCall -> {
                val callableId = calleeSymbol()?.callableId ?: return false
                callableId in emptyFunctions || (callableId in factoryFunctions && hasNoArguments())
            }

            isStringLiteral -> literalValueOrNull == ""

            else -> false
        }

    private fun FirFunctionCall.hasNoArguments(): Boolean =
        argumentListExpressions().all { it is FirVarargArgumentsExpression && it.arguments.isEmpty() }

    private fun sourceText(element: FirElement): String? {
        val source = element.source ?: return null
        if (source.kind != KtRealSourceElementKind) return null
        val text = fileContext.text
        val start = source.startOffset.coerceIn(0, text.length)
        val end = source.endOffset.coerceIn(start, text.length)
        return text.substring(start, end)
    }

    companion object {
        private val emptyFunctions = setOf(
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("emptyList")),
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("emptySet")),
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("emptyMap")),
            CallableId(StandardClassIds.BASE_SEQUENCES_PACKAGE, Name.identifier("emptySequence")),
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("emptyArray")),
        )

        private val factoryFunctions = setOf(
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("listOf")),
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("setOf")),
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("mapOf")),
            CallableId(StandardClassIds.BASE_SEQUENCES_PACKAGE, Name.identifier("sequenceOf")),
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("arrayOf")),
        )
    }
}
