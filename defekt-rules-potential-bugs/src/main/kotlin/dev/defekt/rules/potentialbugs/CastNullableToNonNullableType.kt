package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isNullLiteral
import dev.defekt.fir.utils.isNullable
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.types.ConeFlexibleType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * Reports cast of nullable variable to non-null type. Cast like this can hide `null`
 * problems in your code. The compliant code would be that which will correctly check
 * for two things (nullability and type) and not just one (cast).
 *
 * <noncompliant>
 * fun foo(bar: Any?) {
 *     val x = bar as String
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(bar: Any?) {
 *     val x = checkNotNull(bar) as String
 * }
 *
 * // Alternative
 * fun foo(bar: Any?) {
 *     val x = (bar ?: error("null assertion message")) as String
 * }
 * </compliant>
 */
class CastNullableToNonNullableType(config: Config) :
    Rule(
        config,
        "Nullable type to non-null type cast is found. Consider using two assertions, `null` assertions and type cast"
    ) {

    @Configuration("Whether platform types should be considered as non-nullable and ignored by this rule")
    private val ignorePlatformTypes: Boolean by config(true)

    override fun visitTypeOperatorCall(typeOperatorCall: FirTypeOperatorCall) {
        super.visitTypeOperatorCall(typeOperatorCall)

        if (typeOperatorCall.operation != FirOperation.AS) return
        val source = typeOperatorCall.source ?: return
        if (source.kind != KtRealSourceElementKind) return

        val left = typeOperatorCall.argument
        if (left.isNullLiteral) return

        val targetType = typeOperatorCall.conversionTypeRef.coneTypeOrNull ?: return
        if (targetType.isNullable(session)) return
        if (!isExpressionNullable(left)) return

        val tree = lightTree
        val operationNode = tree?.firstChildOfType(source.lighterASTNode, KtNodeTypes.OPERATION_REFERENCE)
        val leftText = left.source?.let { tree?.textOf(it.lighterASTNode) }.orEmpty()
        val typeRefText = typeOperatorCall.conversionTypeRef.source?.let { tree?.textOf(it.lighterASTNode) }.orEmpty()
        val expressionText = tree?.textOf(source.lighterASTNode).orEmpty()

        val message =
            "Use separate `null` assertion and type cast like ('($leftText ?: " +
                "error(\"null assertion message\")) as $typeRefText') instead of '$expressionText'."
        if (operationNode != null) {
            report(operationNode, message)
        } else {
            report(typeOperatorCall, message)
        }
    }

    private fun isExpressionNullable(expression: FirExpression): Boolean {
        if (!isTypeNullable(expression.resolvedType)) return false
        if (expression is FirSafeCallExpression) {
            val selectorType = (expression.selector as? FirExpression)?.resolvedType
            return isExpressionNullable(expression.receiver) ||
                (selectorType != null && isTypeNullable(selectorType))
        }
        return true
    }

    private fun isTypeNullable(type: ConeKotlinType): Boolean =
        if (type is ConeFlexibleType) {
            if (ignorePlatformTypes) {
                type.lowerBound.isNullable(session)
            } else {
                type.upperBound.isNullable(session)
            }
        } else {
            type.isNullable(session)
        }
}
