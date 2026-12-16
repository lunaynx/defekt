package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isNullLiteral
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.impl.FirDefaultPropertyGetter
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Reports null-checks on mutable properties, as these properties' value can be
 * changed - and thus make the null-check invalid - after the execution of the
 * if-statement.
 *
 * <noncompliant>
 * class A(private var a: Int?) {
 *     fun foo() {
 *         if (a != null) {
 *             println(2 + a!!)
 *         }
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * class A(private val a: Int?) {
 *     fun foo() {
 *         if (a != null) {
 *             println(2 + a)
 *         }
 *     }
 * }
 * </compliant>
 */
class NullCheckOnMutableProperty(config: Config) :
    Rule(
        config,
        "Checking nullability on a mutable property is not useful because the property may be set to null afterwards.",
    ) {

    private val mutableProperties = mutableSetOf<FirPropertySymbol>()
    private val candidateProperties = mutableMapOf<FirPropertySymbol, ArrayDeque<FirWhenExpression>>()
    private val nullCheckOperands: MutableSet<FirElement> = Collections.newSetFromMap(IdentityHashMap())

    override fun preVisit(root: FirFile) {
        mutableProperties.clear()
        candidateProperties.clear()
        nullCheckOperands.clear()

        // collect all non-local mutable properties (var or custom getter) in this file
        root.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitProperty(property: FirProperty) {
                    if (!property.isLocal && (property.isVar || property.hasCustomGetter())) {
                        val _ = mutableProperties.add(property.symbol)
                    }
                    super.visitProperty(property)
                }
            },
        )
    }

    override fun visitEqualityOperatorCall(equalityOperatorCall: FirEqualityOperatorCall) {
        val args = equalityOperatorCall.argumentList.arguments
        if (args.size == 2 && (args[0].isNullLiteral || args[1].isNullLiteral)) {
            val _ = nullCheckOperands.add(args[0].unwrapSmartCast())
            val _ = nullCheckOperands.add(args[1].unwrapSmartCast())
        }
        super.visitEqualityOperatorCall(equalityOperatorCall)
    }

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        if (!whenExpression.isIfExpression) {
            super.visitWhenExpression(whenExpression)
            return
        }

        val condition = whenExpression.branches.firstOrNull()?.condition
        val nonNullChecks = condition?.collectNonNullChecks().orEmpty()

        val modifiedQueues = nonNullChecks.mapNotNull { check ->
            val args = check.argumentList.arguments
            if (args.size != 2) return@mapNotNull null
            val targetExpr = if (args[0].isNullLiteral) args[1] else args[0]
            val access = targetExpr.unwrapSmartCast() as? FirPropertyAccessExpression ?: return@mapNotNull null
            if (access.explicitReceiver != null) return@mapNotNull null
            val symbol = access.resolvedCallableSymbol() as? FirPropertySymbol ?: return@mapNotNull null
            if (symbol !in mutableProperties) return@mapNotNull null
            candidateProperties.getOrPut(symbol) { ArrayDeque() }.also { it.addLast(whenExpression) }
        }

        try {
            super.visitWhenExpression(whenExpression)
        } finally {
            modifiedQueues.forEach { queue ->
                val _ = queue.removeLast()
            }
        }
    }

    override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
        super.visitPropertyAccessExpression(propertyAccessExpression)
        if (propertyAccessExpression in nullCheckOperands) return
        if (propertyAccessExpression.explicitReceiver != null) return
        val symbol = propertyAccessExpression.resolvedCallableSymbol() as? FirPropertySymbol ?: return
        val ifExpression = candidateProperties[symbol]?.lastOrNull() ?: return
        val fqName = symbol.callableId?.asSingleFqName() ?: symbol.name.asString()
        report(ifExpression, "Null-check is being called on mutable property '$fqName'.")
    }

    private fun FirProperty.hasCustomGetter(): Boolean =
        getter != null && getter !is FirDefaultPropertyGetter

    private fun FirExpression.unwrapSmartCast(): FirExpression =
        if (this is FirSmartCastExpression) originalExpression else this

    private fun FirExpression.collectNonNullChecks(): List<FirEqualityOperatorCall> =
        when (this) {
            is FirEqualityOperatorCall -> if (isNonNullCheck()) listOf(this) else emptyList()
            is FirBooleanOperatorExpression -> leftOperand.collectNonNullChecks() + rightOperand.collectNonNullChecks()
            else -> emptyList()
        }

    private fun FirEqualityOperatorCall.isNonNullCheck(): Boolean {
        if (operation != FirOperation.NOT_EQ && operation != FirOperation.NOT_IDENTITY) return false
        val args = argumentList.arguments
        return args.size == 2 && (args[0].isNullLiteral || args[1].isNullLiteral)
    }
}
