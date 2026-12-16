package dev.defekt.rules.standardlibrary

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isPrimitive
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirCallableDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.FirTypeRef
import org.jetbrains.kotlin.fir.types.arrayElementType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Using `Array<Primitive>` leads to implicit boxing and performance hit. Prefer using Kotlin specialized Array
 * Instances.
 *
 * As stated in the Kotlin [documentation](https://kotlinlang.org/docs/arrays.html#primitive-type-arrays) Kotlin has
 * specialized arrays to represent primitive types without boxing overhead, such as `IntArray`, `ByteArray` and so on.
 *
 * <noncompliant>
 * fun function(array: Array<Int>) { }
 *
 * fun returningFunction(): Array<Double> { }
 * </noncompliant>
 *
 * <compliant>
 * fun function(array: IntArray) { }
 *
 * fun returningFunction(): DoubleArray { }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class ArrayPrimitive(config: Config) :
    Rule(config, "Using `Array<Primitive>` leads to implicit boxing and a performance hit.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)
        val callableId = functionCall.calleeSymbol()?.callableId ?: return
        if (callableId !in factoryMethodCallableIds) return

        val returnType = functionCall.resolvedType
        if (returnType.isArrayOfPrimitive()) {
            report(functionCall, description)
        }
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)
        checkCallableDeclaration(namedFunction)
    }

    override fun visitProperty(property: FirProperty) {
        super.visitProperty(property)
        checkCallableDeclaration(property)
    }

    override fun visitValueParameter(valueParameter: FirValueParameter) {
        super.visitValueParameter(valueParameter)
        checkCallableDeclaration(valueParameter)
    }

    private fun checkCallableDeclaration(declaration: FirCallableDeclaration) {
        checkTypeRef(declaration.returnTypeRef)
        declaration.receiverParameter?.typeRef?.let(::checkTypeRef)
    }

    private fun checkTypeRef(typeRef: FirTypeRef) {
        if (typeRef.source?.kind != KtRealSourceElementKind) return
        val coneType = typeRef.coneTypeOrNull ?: return
        repeat(countArrayPrimitives(coneType)) {
            report(typeRef, description)
        }
    }

    private fun countArrayPrimitives(type: ConeKotlinType): Int {
        var count = if (type.isArrayOfPrimitive()) 1 else 0
        for (projection in type.typeArguments) {
            val argType = projection.type ?: continue
            count += countArrayPrimitives(argType)
        }
        return count
    }

    private fun ConeKotlinType.isArrayOfPrimitive(): Boolean =
        classId == StandardClassIds.Array && arrayElementType()?.isPrimitive(session) == true

    companion object {
        private val factoryMethodCallableIds = setOf(
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("arrayOf")),
            CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("emptyArray")),
        )
    }
}
