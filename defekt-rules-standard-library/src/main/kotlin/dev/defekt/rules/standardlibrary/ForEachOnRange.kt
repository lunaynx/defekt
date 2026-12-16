package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall

/**
 * Using the forEach method on ranges has a heavy performance cost. Prefer using simple for loops.
 *
 * Benchmarks have shown that using forEach on a range can have a huge performance cost in comparison to
 * simple for loops. Hence, in most contexts, a simple for loop should be used instead.
 * See more details here:
 * [Exploring Kotlin Hidden Costs - Part 1](https://bladecoder.medium.com/exploring-kotlins-hidden-costs-part-1-fbb9935d9b62)
 * [Exploring Kotlin Hidden Costs - Part 2](https://bladecoder.medium.com/exploring-kotlins-hidden-costs-part-2-324a4a50b70)
 * [Exploring Kotlin Hidden Costs - Part 3](https://bladecoder.medium.com/exploring-kotlins-hidden-costs-part-3-3bf6e0dbf0a4)
 *
 * To solve this code smell, the forEach usage should be replaced by a for loop.
 *
 * <noncompliant>
 * (1..10).forEach {
 *     println(it)
 * }
 * (1 until 10).forEach {
 *     println(it)
 * }
 * (10 downTo 1).forEach {
 *     println(it)
 * }
 * </noncompliant>
 *
 * <compliant>
 * for (i in 1..10) {
 *     println(i)
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class ForEachOnRange(config: Config) :
    Rule(config, "Using the forEach method on ranges has a heavy performance cost. Prefer using simple for loops.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.calleeReference.name.asString() != "forEach") return
        val receiver = functionCall.explicitReceiver ?: return
        if (isRangeOperatorsChainCall(receiver)) {
            report(receiver, description)
        }
    }

    private fun isRangeOperatorsChainCall(expression: FirExpression): Boolean {
        var current: FirExpression? = expression
        while (current is FirFunctionCall) {
            if (current.calleeReference.name.asString() in RANGE_OPERATORS) {
                return true
            }
            current = current.explicitReceiver
        }
        return false
    }

    private companion object {
        private val RANGE_OPERATORS = setOf("rangeTo", "rangeUntil", "downTo", "until")
    }
}
