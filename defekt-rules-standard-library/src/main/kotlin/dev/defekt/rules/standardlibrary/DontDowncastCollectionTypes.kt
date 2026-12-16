package dev.defekt.rules.standardlibrary

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import org.jetbrains.kotlin.fir.expressions.FirOperation
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.expressions.FirTypeOperatorCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Down-casting immutable types from kotlin.collections should be discouraged.
 * The result of the downcast is platform specific and can lead to unexpected crashes.
 * Prefer to use instead the `toMutable<Type>()` functions.
 *
 * <noncompliant>
 * val list : List<Int> = getAList()
 * if (list is MutableList) {
 *     list.add(42)
 * }
 *
 * (list as MutableList).add(42)
 * </noncompliant>
 *
 * <compliant>
 * val list : List<Int> = getAList()
 * list.toMutableList().add(42)
 * </compliant>
 */
class DontDowncastCollectionTypes(config: Config) :
    Rule(
        config,
        "Down-casting immutable collection types is breaking the collection contract.",
    ) {

    override fun visitTypeOperatorCall(typeOperatorCall: FirTypeOperatorCall) {
        super.visitTypeOperatorCall(typeOperatorCall)

        if (typeOperatorCall.operation !in DOWNCAST_OPERATIONS) return
        val leftExpr = typeOperatorCall.argument
        if (leftExpr is FirResolvedQualifier) return
        val leftType = leftExpr.resolvedType.fullyExpandedType(session).classId ?: return
        val rightType = typeOperatorCall.conversionTypeRef.coneTypeOrNull?.fullyExpandedType(session)?.classId ?: return

        if (rightType in mutableTypes[leftType].orEmpty()) {
            val leftClassName = leftType.shortClassName.asString()
            val rightClassName = rightType.shortClassName.asString()
            val suffix = if (rightClassName.startsWith("Mutable")) {
                " Use `to$rightClassName()` instead."
            } else {
                ""
            }
            report(typeOperatorCall, "Down-casting from type $leftClassName to $rightClassName is risky.$suffix")
        }
    }

    companion object {
        private val DOWNCAST_OPERATIONS = setOf(
            FirOperation.IS,
            FirOperation.NOT_IS,
            FirOperation.AS,
            FirOperation.SAFE_AS,
        )

        // kotlin stdlib mutable types plus jvm typealias targets
        private val mutableTypes = mapOf(
            StandardClassIds.List to listOf(
                StandardClassIds.MutableList,
                ClassId.fromString("java/util/ArrayList"),
            ),
            StandardClassIds.Set to listOf(
                StandardClassIds.MutableSet,
                ClassId.fromString("java/util/LinkedHashSet"),
                ClassId.fromString("java/util/HashSet"),
            ),
            StandardClassIds.Map to listOf(
                StandardClassIds.MutableMap,
                ClassId.fromString("java/util/LinkedHashMap"),
                ClassId.fromString("java/util/HashMap"),
            ),
        )
    }
}
