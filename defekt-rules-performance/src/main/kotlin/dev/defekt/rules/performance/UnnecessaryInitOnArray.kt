package dev.defekt.rules.performance

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.isLambdaExpression
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression

/**
 * Flags array constructors that use lambda builders returning the same default value when
 * the default initialization would produce the same result.
 *
 * Using lambda builders like `IntArray(10) { 0 }` creates unnecessary overhead compared to
 * `IntArray(10)` when the lambda returns the default value. The lambda version creates the array
 * and then runs a loop to set each element to the same default value, while the constructor
 * without lambda directly creates an array with default values.
 *
 * <noncompliant>
 * val a = IntArray(10) { 0 }
 * val b = FloatArray(10) { 0F }
 * val c = LongArray(10) { 0L }
 * val d = BooleanArray(10) { false }
 * val e = CharArray(10) { '\u0000' }
 * </noncompliant>
 *
 * <compliant>
 * val a = IntArray(10)
 * val b = FloatArray(10)
 * val c = LongArray(10)
 * val d = BooleanArray(10)
 * val e = CharArray(10)
 *
 * // with side effect(s)
 * val k = IntArray(10) {
 *     println("Some side-effect")
 *     0
 * }
 * </compliant>
 */
class UnnecessaryInitOnArray(config: Config) :
    Rule(
        config,
        "Flags array constructors that use lambda builders returning the same default value when the " +
            "default initialization would produce the same result.",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        val className = functionCall.calleeReference.name.asString()
        val defaultPatterns = arrayTypeDefaultPatterns[className] ?: return

        val lambdaArgument = functionCall.argumentListExpressions()
            .filterIsInstance<FirAnonymousFunctionExpression>()
            .firstOrNull { it.isLambdaExpression }
            ?: return

        val body = lambdaArgument.anonymousFunction.body ?: return
        if (body.statements.size > 1) return

        val singleStatement = body.statements.singleOrNull()
        val returnExpr = (singleStatement as? FirReturnExpression)?.result ?: singleStatement ?: body
        val text = lightTree?.sourceTextOf(returnExpr)?.trim() ?: return

        if (text in defaultPatterns) {
            val message = "Unnecessary lambda builder returning default value. Use constructor without lambda."
            report(Finding(Entity.from(functionCall, fileContext), message))
        }
    }

    companion object {
        private val arrayTypeDefaultPatterns: Map<String, Set<String>> = mapOf(
            "IntArray" to setOf("0", "0.toInt()"),
            "UIntArray" to setOf("0u", "0.toUInt()"),
            "FloatArray" to setOf("0F", "0.0F", "0f", "0.0f", "0.toFloat()"),
            "LongArray" to setOf("0L", "0l", "0.toLong()"),
            "ULongArray" to setOf("0uL", "0.toULong()"),
            "ShortArray" to setOf("0.toShort()", "0"),
            "UShortArray" to setOf("0.toUShort()", "0"),
            "BooleanArray" to setOf("false"),
            "ByteArray" to setOf("0.toByte()", "0"),
            "UByteArray" to setOf("0.toUByte()", "0u"),
            "DoubleArray" to setOf("0.0", "0.toDouble()"),
            "CharArray" to setOf("'\\u0000'", "'\u0000'", "0.toChar()"),
        )
    }
}
