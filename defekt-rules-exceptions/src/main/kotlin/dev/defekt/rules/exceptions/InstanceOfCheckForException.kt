package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName

/**
 * This rule reports `catch` blocks which check for the type of exception via `is` checks or casts.
 * Instead of catching generic exception types and then checking for specific exception types the code should
 * use multiple catch blocks. These catch blocks should then catch the specific exceptions.
 *
 * <noncompliant>
 * fun foo() {
 *     try {
 *         // ... do some I/O
 *     } catch(e: IOException) {
 *         if (e is MyException || (e as MyException) != null) { }
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     try {
 *         // ... do some I/O
 *     } catch(e: MyException) {
 *     } catch(e: IOException) {
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class InstanceOfCheckForException(config: Config) :
    Rule(
        config,
        "Instead of catching for a general exception type and checking for a specific exception type, " +
            "use multiple catch blocks.",
    ) {

    override fun visitCatch(catch: FirCatch) {
        val catchParamSymbol = catch.parameter.symbol
        val catchType = catch.parameter.returnTypeRef.coneTypeOrNull
        catch.block.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitTypeOperatorCall(typeOperatorCall: FirTypeOperatorCall) {
                    if (typeOperatorCall.isCheckForSubTypeOf(catchParamSymbol, catchType)) {
                        report(typeOperatorCall, description)
                    }
                    visitElement(typeOperatorCall)
                }
            },
        )
        visitElement(catch)
    }

    private fun FirTypeOperatorCall.isCheckForSubTypeOf(
        catchParamSymbol: FirPropertySymbol,
        catchType: ConeKotlinType?,
    ): Boolean {
        val isSupportedOp = operation == FirOperation.IS ||
            operation == FirOperation.NOT_IS ||
            operation == FirOperation.AS
        if (!isSupportedOp) return false

        val unwrappedArg = when (val arg = argument) {
            is FirSmartCastExpression -> arg.originalExpression
            else -> arg
        }
        val argSymbol = (unwrappedArg as? FirPropertyAccessExpression)?.resolvedCallableSymbol() ?: return false
        if (argSymbol != catchParamSymbol) return false

        val rightType = conversionTypeRef.coneTypeOrNull
        return if (rightType != null && catchType != null) {
            rightType.isSubtypeOf(catchType, session) && !rightType.isCancellationException()
        } else {
            true
        }
    }

    private fun ConeKotlinType.isCancellationException(): Boolean =
        classId in CANCELLATION_EXCEPTION_CLASS_IDS ||
            fullyExpandedType(session).classId in CANCELLATION_EXCEPTION_CLASS_IDS

    companion object {
        private val CANCELLATION_EXCEPTION_CLASS_IDS = setOf(
            ClassId.topLevel(FqName("kotlinx.coroutines.CancellationException")),
            ClassId.topLevel(FqName("java.util.concurrent.CancellationException")),
        )
    }
}
