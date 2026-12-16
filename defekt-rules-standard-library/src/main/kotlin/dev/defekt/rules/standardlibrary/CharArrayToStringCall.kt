package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isCallTo
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Reports `CharArray.toString()` calls that do not return the expected result.
 *
 * <noncompliant>
 * val s = ""
 * val charArray = "hello😅".toCharArray()
 *
 * println("$s$charArray") // [C@4f023edb
 * println(charArray.toString()) // [C@4f023edb
 * println(s + charArray) // [C@4f023edb
 * </noncompliant>
 *
 * <compliant>
 * println("$s${charArray.concatToString()}") // hello😅
 * println(charArray.concatToString()) // hello😅
 * println(s + charArray.concatToString()) // hello😅
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class CharArrayToStringCall(config: Config) :
    Rule(
        config,
        "`CharArray.toString()` call does not return expected result.",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.isCallTo(StandardClassIds.Any, "toString")) {
            val receiver = functionCall.explicitReceiver ?: functionCall.dispatchReceiver
            if (receiver != null && receiver.isCharArray()) {
                reportCharArray(functionCall)
            }
            return
        }

        if (functionCall.isCallTo(StandardClassIds.String, "plus") && functionCall.isString()) {
            val right = functionCall.argumentList.arguments.singleOrNull() ?: return
            if (right.isCharArray()) {
                reportCharArray(right)
            }
        }
    }

    override fun visitStringConcatenationCall(stringConcatenationCall: FirStringConcatenationCall) {
        super.visitStringConcatenationCall(stringConcatenationCall)

        for (argument in stringConcatenationCall.argumentList.arguments) {
            if (argument.isCharArray()) {
                reportCharArray(argument)
            }
        }
    }

    private fun FirExpression.isCharArray(): Boolean = resolvedType.classId == charArrayClassId

    private fun FirExpression.isString(): Boolean = resolvedType.classId == StandardClassIds.String

    private fun reportCharArray(expression: FirExpression) {
        report(expression, "Use `concatToString()` call instead of `toString()` call.")
    }

    companion object {
        private val charArrayClassId = ClassId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("CharArray"))
    }
}
