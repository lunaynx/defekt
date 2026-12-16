package dev.defekt.fir.utils

import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.resolve.providers.symbolProvider
import org.jetbrains.kotlin.fir.types.ConeClassLikeType
import org.jetbrains.kotlin.fir.types.ConeDefinitelyNotNullType
import org.jetbrains.kotlin.fir.types.ConeFlexibleType
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.ConeStarProjection
import org.jetbrains.kotlin.fir.types.ConeTypeProjection
import org.jetbrains.kotlin.fir.types.canBeNull
import org.jetbrains.kotlin.fir.types.classId as firClassId
import org.jetbrains.kotlin.fir.types.constructClassLikeType
import org.jetbrains.kotlin.fir.types.isAny as firIsAny
import org.jetbrains.kotlin.fir.types.isArrayTypeOrNullableArrayType
import org.jetbrains.kotlin.fir.types.isBasicSuspendFunctionType
import org.jetbrains.kotlin.fir.types.isBoolean as firIsBoolean
import org.jetbrains.kotlin.fir.types.isChar as firIsChar
import org.jetbrains.kotlin.fir.types.isMarkedNullable as firIsMarkedNullable
import org.jetbrains.kotlin.fir.types.isNonReflectFunctionType
import org.jetbrains.kotlin.fir.types.isNothing as firIsNothing
import org.jetbrains.kotlin.fir.types.isPrimitive as firIsPrimitive
import org.jetbrains.kotlin.fir.types.isPrimitiveNumberOrNullableType
import org.jetbrains.kotlin.fir.types.isString as firIsString
import org.jetbrains.kotlin.fir.types.isSubtypeOf as firIsSubtypeOf
import org.jetbrains.kotlin.fir.types.isUnit as firIsUnit
import org.jetbrains.kotlin.fir.types.lowerBoundIfFlexible
import org.jetbrains.kotlin.fir.types.upperBoundIfFlexible
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

private val JAVA_EXCEPTION_CLASS_ID = ClassId(FqName("java.lang"), Name.identifier("Exception"))
private val KOTLIN_EXCEPTION_CLASS_ID = ClassId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("Exception"))
private val JAVA_ERROR_CLASS_ID = ClassId(FqName("java.lang"), Name.identifier("Error"))
private val KOTLIN_ERROR_CLASS_ID = ClassId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("Error"))
private val COROUTINE_SCOPE_CLASS_ID = ClassId(FqName("kotlinx.coroutines"), Name.identifier("CoroutineScope"))
private val JOB_CLASS_ID = ClassId(FqName("kotlinx.coroutines"), Name.identifier("Job"))
private val DEFERRED_CLASS_ID = ClassId(FqName("kotlinx.coroutines"), Name.identifier("Deferred"))
private val FLOW_CLASS_ID = ClassId(FqName("kotlinx.coroutines.flow"), Name.identifier("Flow"))

/**
 * Returns `true` if this type can hold `null` in the given [session] (including nullable type parameters and flexible types).
 */
fun ConeKotlinType.isNullable(session: FirSession): Boolean = canBeNull(session)

/**
 * Returns `true` if this type is explicitly marked nullable (`T?`).
 */
val ConeKotlinType.isMarkedNullable: Boolean
    get() = firIsMarkedNullable

/**
 * Returns `true` if this type is a flexible (platform) type (`T!`).
 */
val ConeKotlinType.isFlexible: Boolean
    get() = this is ConeFlexibleType

/**
 * Returns `true` if this type is a flexible type whose bounds differ in nullability (`T..T?`).
 */
val ConeKotlinType.hasFlexibleNullability: Boolean
    get() = this is ConeFlexibleType && !lowerBound.firIsMarkedNullable && upperBound.firIsMarkedNullable

/**
 * Returns the underlying rigid/non-wrapper type, unwrapping flexible and definitely-not-null wrappers.
 */
val ConeKotlinType.unwrappedType: ConeKotlinType
    get() = when (this) {
        is ConeFlexibleType -> lowerBound.unwrappedType
        is ConeDefinitelyNotNullType -> original.unwrappedType
        else -> this
    }

/**
 * Returns the [ClassId] of this type (unwrapping flexible and definitely-not-null types), or `null` if not class-like.
 */
val ConeKotlinType.classId: ClassId?
    get() = unwrappedType.firClassId

/**
 * Returns the fully qualified name of this type (for example `kotlin.String`), or `null` if not class-like.
 */
val ConeKotlinType.fqName: String?
    get() = classId?.asFqNameString()

/**
 * Returns the type arguments of this type (after unwrapping flexible/definitely-not-null wrappers) as a list.
 */
fun ConeKotlinType.typeArgumentList(): List<ConeTypeProjection> = unwrappedType.typeArguments.toList()

/**
 * Returns `true` if this type is a subtype of [other] in [session].
 */
fun ConeKotlinType.isSubtypeOf(other: ConeKotlinType, session: FirSession): Boolean =
    firIsSubtypeOf(other, session)

/**
 * Returns `true` if this type (ignoring platform flexibility) is a subtype of the class identified by [superTypeClassId]
 * with star-projected type arguments in [session].
 */
fun ConeKotlinType.isSubtypeOf(superTypeClassId: ClassId, session: FirSession): Boolean {
    if (classId == superTypeClassId && !upperBoundIfFlexible().firIsMarkedNullable) {
        return true
    }
    val superSymbol = session.symbolProvider.getClassLikeSymbolByClassId(superTypeClassId) ?: return false
    val projections = Array<ConeTypeProjection>(superSymbol.typeParameterSymbols.size) { ConeStarProjection }
    val superType = superTypeClassId.constructClassLikeType(projections, isMarkedNullable = false)
    return lowerBoundIfFlexible().firIsSubtypeOf(superType, session)
}

/**
 * Returns `true` if this type is non-null `kotlin.Unit`.
 */
fun ConeKotlinType.isUnit(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().firIsUnit

/**
 * Returns `true` if this type is non-null `kotlin.Nothing`.
 */
fun ConeKotlinType.isNothing(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().firIsNothing

/**
 * Returns `true` if this type is `kotlin.Any` (non-null).
 */
fun ConeKotlinType.isAny(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().firIsAny

/**
 * Returns `true` if this type is `kotlin.String` (non-null).
 */
fun ConeKotlinType.isString(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().firIsString

/**
 * Returns `true` if this type is `kotlin.Boolean` (non-null).
 */
fun ConeKotlinType.isBoolean(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().firIsBoolean

/**
 * Returns `true` if this type is `kotlin.Char` (non-null).
 */
fun ConeKotlinType.isChar(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().firIsChar

/**
 * Returns `true` if this type is a non-null primitive numeric type (`Byte`, `Short`, `Int`, `Long`, `Float`, `Double`).
 */
fun ConeKotlinType.isPrimitiveNumber(session: FirSession): Boolean {
    if (isNullable(session)) return false
    val lower = lowerBoundIfFlexible()
    return lower.isPrimitiveNumberOrNullableType && !lower.firIsChar && !lower.firIsBoolean
}

/**
 * Returns `true` if this type is a non-null Kotlin primitive type (`Boolean`, `Char`, `Byte`, `Short`, `Int`, `Long`, `Float`, `Double`).
 */
fun ConeKotlinType.isPrimitive(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().firIsPrimitive

/**
 * Returns `true` if this type is `kotlin.Array` or one of the primitive arrays (for example `IntArray`).
 */
fun ConeKotlinType.isArrayOrPrimitiveArray(session: FirSession): Boolean =
    !isNullable(session) && lowerBoundIfFlexible().isArrayTypeOrNullableArrayType

/**
 * Returns `true` if this type is a subtype of `kotlin.collections.Collection<*>` in [session].
 */
fun ConeKotlinType.isCollection(session: FirSession): Boolean =
    isSubtypeOf(StandardClassIds.Collection, session)

/**
 * Returns `true` if this type is a subtype of `kotlin.collections.MutableCollection<*>` in [session].
 */
fun ConeKotlinType.isMutableCollection(session: FirSession): Boolean =
    isSubtypeOf(StandardClassIds.MutableCollection, session) ||
        (classId in MUTABLE_COLLECTION_CLASS_IDS && !isNullable(session))

/**
 * Returns `true` if this type is a subtype of `kotlin.collections.Iterable<*>` in [session].
 */
fun ConeKotlinType.isIterable(session: FirSession): Boolean =
    isSubtypeOf(StandardClassIds.Iterable, session)

/**
 * Returns `true` if this type is a subtype of `kotlin.sequences.Sequence<*>` in [session].
 */
fun ConeKotlinType.isSequence(session: FirSession): Boolean =
    isSubtypeOf(StandardClassIds.Sequence, session)

/**
 * Returns `true` if this type is a subtype of `kotlin.collections.Map<*, *>` in [session].
 */
fun ConeKotlinType.isMap(session: FirSession): Boolean =
    isSubtypeOf(StandardClassIds.Map, session)

/**
 * Returns `true` if this type is a Kotlin function type (`FunctionN` or `SuspendFunctionN`) in [session].
 */
fun ConeKotlinType.isFunctionType(session: FirSession): Boolean =
    lowerBoundIfFlexible().isNonReflectFunctionType(session)

/**
 * Returns `true` if this type is a Kotlin suspending function type (`SuspendFunctionN`) in [session].
 */
fun ConeKotlinType.isSuspendFunctionType(session: FirSession): Boolean =
    lowerBoundIfFlexible().isBasicSuspendFunctionType(session)

/**
 * Returns `true` if this type is a subtype of `kotlin.Throwable` in [session].
 */
fun ConeKotlinType.isThrowable(session: FirSession): Boolean =
    isSubtypeOf(StandardClassIds.Throwable, session)

/**
 * Returns `true` if this type is a subtype of `kotlin.Exception` / `java.lang.Exception` in [session].
 */
fun ConeKotlinType.isException(session: FirSession): Boolean =
    isSubtypeOf(JAVA_EXCEPTION_CLASS_ID, session) || isSubtypeOf(KOTLIN_EXCEPTION_CLASS_ID, session)

/**
 * Returns `true` if this type is a subtype of `kotlin.Error` / `java.lang.Error` in [session].
 */
fun ConeKotlinType.isError(session: FirSession): Boolean =
    isSubtypeOf(JAVA_ERROR_CLASS_ID, session) || isSubtypeOf(KOTLIN_ERROR_CLASS_ID, session)

/**
 * Returns `true` if this type is a subtype of `kotlinx.coroutines.CoroutineScope` in [session].
 */
fun ConeKotlinType.isCoroutineScope(session: FirSession): Boolean =
    isSubtypeOf(COROUTINE_SCOPE_CLASS_ID, session)

/**
 * Returns `true` if this type is a subtype of `kotlinx.coroutines.Job` in [session].
 */
fun ConeKotlinType.isJob(session: FirSession): Boolean =
    isSubtypeOf(JOB_CLASS_ID, session)

/**
 * Returns `true` if this type is a subtype of `kotlinx.coroutines.Deferred<*>` in [session].
 */
fun ConeKotlinType.isDeferred(session: FirSession): Boolean =
    isSubtypeOf(DEFERRED_CLASS_ID, session)

/**
 * Returns `true` if this type is a subtype of `kotlinx.coroutines.flow.Flow<*>` in [session].
 */
fun ConeKotlinType.isFlow(session: FirSession): Boolean =
    isSubtypeOf(FLOW_CLASS_ID, session)

/**
 * Returns the [ConeClassLikeType] view of this type if it is class-like (after unwrapping), or `null`.
 */
fun ConeKotlinType.asClassLikeTypeOrNull(): ConeClassLikeType? = unwrappedType as? ConeClassLikeType
