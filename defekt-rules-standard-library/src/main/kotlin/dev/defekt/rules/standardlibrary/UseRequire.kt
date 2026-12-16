package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isStringLiteral
import dev.defekt.fir.utils.isStringTemplate
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Kotlin provides a much more concise way to check preconditions than to manually throw an
 * IllegalArgumentException.
 *
 * <noncompliant>
 * if (value == null) throw IllegalArgumentException("value should not be null")
 * if (value < 0) throw IllegalArgumentException("value is $value but should be at least 0")
 * </noncompliant>
 *
 * <compliant>
 * requireNotNull(value) { "value should not be null" }
 * require(value >= 0) { "value is $value but should be at least 0" }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UseRequire(config: Config) :
    Rule(
        config,
        "Use require() instead of throwing an IllegalArgumentException."
    ) {

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        super.visitWhenExpression(whenExpression)
        if (!whenExpression.isIfExpression) return

        for (branch in whenExpression.branches) {
            val throwExpression = branch.result.statements.singleOrNull() as? FirThrowExpression ?: continue
            val exceptionCall = throwExpression.exception as? FirFunctionCall ?: continue
            if (exceptionCall.calleeSymbol() !is FirConstructorSymbol) continue
            val exceptionClassId = exceptionCall.resolvedType.fullyExpandedType(session).classId
            if (exceptionClassId !in illegalArgumentExceptionClassIds) continue

            val args = exceptionCall.argumentListExpressions()
            if (args.isEmpty() || args.singleOrNull()?.isStringArgument() == true) {
                report(throwExpression, description)
            }
        }
    }

    private fun FirExpression.isStringArgument(): Boolean {
        val expr = (this as? FirWrappedArgumentExpression)?.expression ?: this
        return expr.isStringLiteral || expr.isStringTemplate || expr.resolvedType.classId == StandardClassIds.String
    }

    companion object {
        private val illegalArgumentExceptionClassIds = setOf(
            ClassId(FqName("java.lang"), Name.identifier("IllegalArgumentException")),
            ClassId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("IllegalArgumentException")),
        )
    }
}
