package dev.defekt.fir.utils

import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.declarations.FirVariable
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirLoop
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirResolvedArgumentList
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenBranch
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.references.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirFunctionSymbol
import org.jetbrains.kotlin.name.ClassId

/**
 * Returns the resolved [FirCallableSymbol] referenced by this [FirQualifiedAccessExpression], or `null`.
 */
fun FirQualifiedAccessExpression.resolvedCallableSymbol(): FirCallableSymbol<*>? =
    calleeReference.toResolvedCallableSymbol()

/**
 * Returns the resolved [FirFunctionSymbol] (or [FirCallableSymbol]) invoked by this [FirFunctionCall], or `null`.
 */
fun FirFunctionCall.calleeSymbol(): FirCallableSymbol<*>? = resolvedCallableSymbol()

/**
 * Returns the dot-separated fully qualified name of this [FirCallableSymbol] (for example `kotlin.io.println`
 * or `java.time.LocalDate.now`, and `<classFqName>.<init>` for constructors).
 */
fun FirCallableSymbol<*>.fqName(): String {
    if (this is FirConstructorSymbol) {
        val classFqName = callableId.classId?.asFqNameString() ?: resolvedReturnType.fqName
        return if (classFqName != null) "$classFqName.<init>" else "<init>"
    }
    return callableId?.asSingleFqName()?.asString() ?: name.asString()
}

/**
 * Returns `true` if this [FirFunctionCall] resolves to a callable whose [fqName] equals [fqName].
 */
fun FirFunctionCall.isCallTo(fqName: String): Boolean =
    calleeSymbol()?.fqName() == fqName

/**
 * Returns `true` if this [FirFunctionCall] resolves to a member named [name] declared on [classId].
 */
fun FirFunctionCall.isCallTo(classId: ClassId, name: String): Boolean {
    val callableId = calleeSymbol()?.callableId ?: return false
    return callableId.classId == classId && callableId.callableName.asString() == name
}

/**
 * Returns all argument expressions passed to this [FirFunctionCall] in call order.
 */
fun FirFunctionCall.argumentListExpressions(): List<FirExpression> = argumentList.arguments

/**
 * Returns the mapping of each passed argument expression to its target [FirValueParameter], or an empty map
 * if the argument list is not resolved.
 */
fun FirFunctionCall.resolvedArgumentMapping(): Map<FirExpression, FirValueParameter> {
    val resolvedList = argumentList as? FirResolvedArgumentList ?: return emptyMap()
    return resolvedList.mapping
}

/**
 * Returns `true` if this [FirExpression] is used for its value within [parent] rather than discarded as a statement.
 */
fun FirExpression.isUsedAsExpression(parent: FirElement): Boolean =
    when (parent) {
        is FirBlock -> {
            val statements = parent.statements
            statements.isNotEmpty() && statements.last() === this
        }

        is FirLoop -> parent.condition === this

        is FirVariableAssignment -> parent.rValue === this || parent.lValue === this

        is FirVariable -> parent.initializer === this || parent.delegate === this

        is FirReturnExpression -> parent.result === this

        is FirThrowExpression -> parent.exception === this

        is FirWhenExpression -> parent.subjectVariable?.initializer === this

        is FirWhenBranch -> parent.condition === this || parent.result === this

        is FirCall, is FirQualifiedAccessExpression, is FirExpression -> true

        is FirAnonymousFunction, is FirFunction -> false

        else -> false
    }
