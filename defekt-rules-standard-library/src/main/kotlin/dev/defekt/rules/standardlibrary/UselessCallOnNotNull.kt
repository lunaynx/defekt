package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isNullable
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.expressions.FirCheckedSafeCallSubject
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.FirWrappedArgumentExpression
import org.jetbrains.kotlin.fir.types.arrayElementType
import org.jetbrains.kotlin.fir.types.hasError
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds.BASE_COLLECTIONS_PACKAGE
import org.jetbrains.kotlin.name.StandardClassIds.BASE_SEQUENCES_PACKAGE
import org.jetbrains.kotlin.name.StandardClassIds.BASE_TEXT_PACKAGE

/*
 * Rule adapted from Kotlin's IntelliJ plugin:
 * https://github.com/JetBrains/kotlin/blob/f5d0a38629e7d2e7017ee645dc4d4bee60614e93/idea/src/org/jetbrains/kotlin/idea/inspections/collections/UselessCallOnNotNullInspection.kt
 */

/**
 * The Kotlin stdlib provides some functions that are designed to operate on references that may be null. These
 * functions can also be called on non-nullable references or on collections or sequences that are known to be empty -
 * the calls are redundant in this case and can be removed or should be changed to a call that does not check whether
 * the value is null or not.
 *
 * <noncompliant>
 * val testList = listOf("string").orEmpty()
 * val testList2 = listOf("string").orEmpty().map { _ }
 * val testList3 = listOfNotNull("string")
 * val testString = ""?.isNullOrBlank()
 * </noncompliant>
 *
 * <compliant>
 * val testList = listOf("string")
 * val testList2 = listOf("string").map { }
 * val testList3 = listOf("string")
 * val testString = ""?.isBlank()
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class UselessCallOnNotNull(config: Config) :
    Rule(
        config,
        "This call on a non-null reference may be reduced or removed. " +
            "Some calls are intended to be called on nullable collection or text types (e.g. `String?`)." +
            "When this call is used on a reference to a non-null type " +
            "(e.g. `String`) it is redundant and will have no effect, so it can be removed."
    ) {

    override fun visitSafeCallExpression(safeCallExpression: FirSafeCallExpression) {
        super.visitSafeCallExpression(safeCallExpression)
        val selector = safeCallExpression.selector as? FirFunctionCall ?: return
        checkUselessQualifiedCall(target = safeCallExpression, receiver = safeCallExpression.receiver, call = selector)
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        val explicitReceiver = functionCall.explicitReceiver
        if (explicitReceiver != null && explicitReceiver !is FirCheckedSafeCallSubject) {
            checkUselessQualifiedCall(target = functionCall, receiver = explicitReceiver, call = functionCall)
        }

        checkOfNotNullCall(functionCall)
    }

    private fun checkUselessQualifiedCall(target: FirElement, receiver: FirExpression, call: FirFunctionCall) {
        val calleeText = call.calleeReference.name.asString()
        if (calleeText !in uselessCallNames) return

        val receiverType = receiver.resolvedType
        if (receiverType.hasError() || receiverType.isNullable(session)) return

        val callableId = call.calleeSymbol()?.callableId ?: return
        val conversion = uselessCallFqNames[callableId] ?: return

        val message = if (conversion.replacementName != null) {
            "Replace $calleeText with ${conversion.replacementName}"
        } else {
            "Remove redundant call to $calleeText"
        }
        report(target, message)
    }

    private fun checkOfNotNullCall(functionCall: FirFunctionCall) {
        val calleeText = functionCall.calleeReference.name.asString()
        if (calleeText !in ofNotNullNames) return

        val callableId = functionCall.calleeSymbol()?.callableId ?: return
        val replacementName = ofNotNullFqNames[callableId]?.replacementName ?: return

        val hasNullableType = functionCall.argumentListExpressions().any { it.hasNullableOrUnknownArgumentType() }
        if (!hasNullableType) {
            report(functionCall, "Replace $calleeText with $replacementName")
        }
    }

    private fun FirExpression.hasNullableOrUnknownArgumentType(): Boolean =
        when (this) {
            is FirVarargArgumentsExpression -> arguments.any { it.hasNullableOrUnknownArgumentType() }
            is FirWrappedArgumentExpression -> {
                if (isSpread) {
                    val elementType = expression.resolvedType.arrayElementType()
                    elementType == null || elementType.hasError() || elementType.isNullable(session)
                } else {
                    expression.hasNullableOrUnknownArgumentType()
                }
            }
            else -> {
                val type = resolvedType
                type.hasError() || type.isNullable(session)
            }
        }

    private data class Conversion(val replacementName: String? = null)

    companion object {
        private val uselessCallFqNames = mapOf(
            callableId(BASE_COLLECTIONS_PACKAGE, "orEmpty") to Conversion(),
            callableId(BASE_SEQUENCES_PACKAGE, "orEmpty") to Conversion(),
            callableId(BASE_TEXT_PACKAGE, "orEmpty") to Conversion(),
            callableId(BASE_TEXT_PACKAGE, "isNullOrEmpty") to Conversion("isEmpty"),
            callableId(BASE_TEXT_PACKAGE, "isNullOrBlank") to Conversion("isBlank"),
            callableId(BASE_COLLECTIONS_PACKAGE, "isNullOrEmpty") to Conversion("isEmpty"),
        )

        private val uselessCallNames = uselessCallFqNames.keys.map { it.callableName.asString() }.toSet()

        private val ofNotNullFqNames = mapOf(
            callableId(BASE_COLLECTIONS_PACKAGE, "listOfNotNull") to Conversion("listOf"),
            callableId(BASE_COLLECTIONS_PACKAGE, "setOfNotNull") to Conversion("setOf"),
        )

        private val ofNotNullNames = ofNotNullFqNames.keys.map { it.callableName.asString() }.toSet()

        private fun callableId(pkg: FqName, callable: String) = CallableId(pkg, Name.identifier(callable))
    }
}
