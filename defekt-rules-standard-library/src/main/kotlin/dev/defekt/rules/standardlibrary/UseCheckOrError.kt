package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isStringLiteral
import dev.defekt.fir.utils.isStringTemplate
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Kotlin provides a concise way to check invariants as well as pre- and post-conditions.
 * Prefer them instead of manually throwing an IllegalStateException.
 *
 * <noncompliant>
 * if (value == null) throw IllegalStateException("value should not be null")
 * if (value < 0) throw IllegalStateException("value is $value but should be at least 0")
 * when(a) {
 *     1 -> doSomething()
 *     else -> throw IllegalStateException("Unexpected value")
 * }
 * </noncompliant>
 *
 * <compliant>
 * checkNotNull(value) { "value should not be null" }
 * check(value >= 0) { "value is $value but should be at least 0" }
 * when(a) {
 *     1 -> doSomething()
 *     else -> error("Unexpected value")
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UseCheckOrError(config: Config) :
    Rule(
        config,
        "Use check() or error() instead of throwing an IllegalStateException."
    ) {

    private val skippedLambdaThrows = mutableSetOf<FirThrowExpression>()

    override fun visitAnonymousFunction(anonymousFunction: FirAnonymousFunction) {
        val skippedThrow = anonymousFunction.singleLambdaThrowOrNull()
        if (skippedThrow != null) {
            val _ = skippedLambdaThrows.add(skippedThrow)
        }
        try {
            super.visitAnonymousFunction(anonymousFunction)
        } finally {
            if (skippedThrow != null) {
                val _ = skippedLambdaThrows.remove(skippedThrow)
            }
        }
    }

    override fun visitThrowExpression(throwExpression: FirThrowExpression) {
        super.visitThrowExpression(throwExpression)
        if (throwExpression in skippedLambdaThrows) return

        val exceptionCall = throwExpression.exception as? FirFunctionCall ?: return
        if (exceptionCall.calleeSymbol() !is FirConstructorSymbol) return
        val exceptionClassId = exceptionCall.resolvedType.fullyExpandedType(session).classId
        if (exceptionClassId !in illegalStateExceptionClassIds) return

        val args = exceptionCall.argumentListExpressions()
        if (args.isEmpty() || args.singleOrNull()?.isStringArgument() == true) {
            report(throwExpression, description)
        }
    }

    private fun FirAnonymousFunction.singleLambdaThrowOrNull(): FirThrowExpression? {
        if (!isLambda) return null
        val singleStatement = body?.statements?.singleOrNull() ?: return null
        return when (singleStatement) {
            is FirThrowExpression -> singleStatement
            is FirReturnExpression ->
                if (singleStatement.source?.kind != KtRealSourceElementKind) {
                    singleStatement.result as? FirThrowExpression
                } else {
                    null
                }
            else -> null
        }
    }

    private fun FirExpression.isStringArgument(): Boolean {
        val expr = (this as? FirWrappedArgumentExpression)?.expression ?: this
        return expr.isStringLiteral || expr.isStringTemplate || expr.resolvedType.classId == StandardClassIds.String
    }

    companion object {
        private val illegalStateExceptionClassIds = setOf(
            ClassId(FqName("java.lang"), Name.identifier("IllegalStateException")),
            ClassId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("IllegalStateException")),
        )
    }
}
