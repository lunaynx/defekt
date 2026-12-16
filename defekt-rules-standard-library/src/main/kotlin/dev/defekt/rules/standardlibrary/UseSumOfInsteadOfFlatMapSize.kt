package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isSubtypeOf
import org.jetbrains.kotlin.fir.expressions.FirCheckedSafeCallSubject
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.unwrapSmartcastExpression
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Turn on this rule to flag `flatMap` and `size/count` calls that can be replaced with a `sumOf` call.
 *
 * <noncompliant>
 * class Foo(val foo: List<Int>)
 * list.flatMap { it.foo }.size
 * list.flatMap { it.foo }.count()
 * list.flatMap { it.foo }.count { it > 2 }
 * listOf(listOf(1), listOf(2, 3)).flatten().size
 * </noncompliant>
 *
 * <compliant>
 * list.sumOf { it.foo.size }
 * list.sumOf { it.foo.count() }
 * list.sumOf { it.foo.count { foo -> foo > 2 } }
 * listOf(listOf(1), listOf(2, 3)).sumOf { it.size }
 * </compliant>
 */
class UseSumOfInsteadOfFlatMapSize(config: Config) :
    Rule(
        config,
        "Use `sumOf` instead of `flatMap` and `size/count` calls"
    ) {

    override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
        super.visitPropertyAccessExpression(propertyAccessExpression)

        if (propertyAccessExpression.calleeReference.name.asString() != "size") return
        val receiver = propertyAccessExpression.explicitReceiver ?: return
        val flatMapCall = extractFlatMapOrFlattenCall(receiver) ?: return
        if (!receiver.resolvedType.isSubtypeOf(StandardClassIds.List, session)) return

        val calleeText = flatMapCall.calleeReference.name.asString()
        report(flatMapCall, "Use 'sumOf' instead of '$calleeText' and 'size'")
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.calleeSymbol()?.callableId != countCallableId) return
        val receiver = functionCall.explicitReceiver ?: return
        val flatMapCall = extractFlatMapOrFlattenCall(receiver) ?: return

        val calleeText = flatMapCall.calleeReference.name.asString()
        report(flatMapCall, "Use 'sumOf' instead of '$calleeText' and 'count'")
    }

    private fun extractFlatMapOrFlattenCall(receiver: FirExpression): FirFunctionCall? {
        val unwrapped = when (receiver) {
            is FirCheckedSafeCallSubject -> receiver.originalReceiverRef.value
            else -> receiver
        }.unwrapSmartcastExpression()
        val call = when (unwrapped) {
            is FirFunctionCall -> unwrapped
            is FirSafeCallExpression -> unwrapped.selector as? FirFunctionCall
            else -> null
        } ?: return null
        return call.takeIf { it.calleeSymbol()?.callableId in flatMapAndFlattenCallableIds }
    }

    companion object {
        private val flatMapAndFlattenCallableIds = setOf(
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("flatMap")),
            CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("flatten")),
        )

        private val countCallableId = CallableId(StandardClassIds.BASE_COLLECTIONS_PACKAGE, Name.identifier("count"))
    }
}
