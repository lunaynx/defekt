package dev.defekt.fir.utils

import org.jetbrains.kotlin.config.LanguageVersionSettings
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.EffectiveVisibility
import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.fir.FirAnnotationContainer
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirCallableDeclaration
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirClassLikeDeclaration
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirEnumEntry
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.declarations.utils.effectiveVisibility as firEffectiveVisibility
import org.jetbrains.kotlin.fir.declarations.utils.hasBody as firHasBody
import org.jetbrains.kotlin.fir.declarations.utils.isAbstract as firIsAbstract
import org.jetbrains.kotlin.fir.declarations.utils.isActual as firIsActual
import org.jetbrains.kotlin.fir.declarations.utils.isCompanion as firIsCompanion
import org.jetbrains.kotlin.fir.declarations.utils.isConst as firIsConst
import org.jetbrains.kotlin.fir.declarations.utils.isData as firIsData
import org.jetbrains.kotlin.fir.declarations.utils.isEnumClass as firIsEnumClass
import org.jetbrains.kotlin.fir.declarations.utils.isExpect as firIsExpect
import org.jetbrains.kotlin.fir.declarations.utils.isExtension as firIsExtension
import org.jetbrains.kotlin.fir.declarations.utils.isExternal as firIsExternal
import org.jetbrains.kotlin.fir.declarations.utils.isFinal as firIsFinal
import org.jetbrains.kotlin.fir.declarations.utils.isInfix as firIsInfix
import org.jetbrains.kotlin.fir.declarations.utils.isInline as firIsInline
import org.jetbrains.kotlin.fir.declarations.utils.isInlineOrValue as firIsInlineOrValue
import org.jetbrains.kotlin.fir.declarations.utils.isInner as firIsInner
import org.jetbrains.kotlin.fir.declarations.utils.isInterface as firIsInterface
import org.jetbrains.kotlin.fir.declarations.utils.isLateInit as firIsLateInit
import org.jetbrains.kotlin.fir.declarations.utils.isLocal as firIsLocal
import org.jetbrains.kotlin.fir.declarations.utils.isOpen as firIsOpen
import org.jetbrains.kotlin.fir.declarations.utils.isOperator as firIsOperator
import org.jetbrains.kotlin.fir.declarations.utils.isOverride as firIsOverride
import org.jetbrains.kotlin.fir.declarations.utils.isSealed as firIsSealed
import org.jetbrains.kotlin.fir.declarations.utils.isSuspend as firIsSuspend
import org.jetbrains.kotlin.fir.declarations.utils.isTailRec as firIsTailRec
import org.jetbrains.kotlin.fir.declarations.utils.visibility as firVisibility
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.isAny
import org.jetbrains.kotlin.fir.types.isBoolean
import org.jetbrains.kotlin.fir.types.isInt
import org.jetbrains.kotlin.fir.types.isNullableAny
import org.jetbrains.kotlin.fir.types.isString
import org.jetbrains.kotlin.fir.types.isUnit
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Returns `true` if this member declaration has the `override` modifier.
 */
val FirMemberDeclaration.isOverride: Boolean
    get() = firIsOverride

/**
 * Returns `true` if this member declaration is `abstract`.
 */
val FirMemberDeclaration.isAbstract: Boolean
    get() = firIsAbstract

/**
 * Returns `true` if this member declaration is `open`.
 */
val FirMemberDeclaration.isOpen: Boolean
    get() = firIsOpen

/**
 * Returns `true` if this member declaration is `final`.
 */
val FirMemberDeclaration.isFinal: Boolean
    get() = firIsFinal

/**
 * Returns `true` if this class is a `data` class.
 */
val FirRegularClass.isData: Boolean
    get() = firIsData

/**
 * Returns `true` if this member declaration has the `inline` modifier.
 */
val FirMemberDeclaration.isInline: Boolean
    get() = firIsInline

/**
 * Returns `true` if this class is an `inline` or `value` class.
 */
val FirClass.isValue: Boolean
    get() = firIsInlineOrValue

/**
 * Returns `true` if this member declaration has the `suspend` modifier.
 */
val FirMemberDeclaration.isSuspend: Boolean
    get() = firIsSuspend

/**
 * Returns `true` if this class is a `companion object`.
 */
val FirRegularClass.isCompanion: Boolean
    get() = firIsCompanion

/**
 * Returns `true` if this member declaration has the `operator` modifier.
 */
val FirMemberDeclaration.isOperator: Boolean
    get() = firIsOperator

/**
 * Returns `true` if this member declaration has the `infix` modifier.
 */
val FirMemberDeclaration.isInfix: Boolean
    get() = firIsInfix

/**
 * Returns `true` if this member declaration has the `tailrec` modifier.
 */
val FirMemberDeclaration.isTailRec: Boolean
    get() = firIsTailRec

/**
 * Returns `true` if this member declaration has the `external` modifier.
 */
val FirMemberDeclaration.isExternal: Boolean
    get() = firIsExternal

/**
 * Returns `true` if this member declaration has the `expect` modifier.
 */
val FirMemberDeclaration.isExpect: Boolean
    get() = firIsExpect

/**
 * Returns `true` if this member declaration has the `actual` modifier.
 */
val FirMemberDeclaration.isActual: Boolean
    get() = firIsActual

/**
 * Returns `true` if this member declaration has the `const` modifier.
 */
val FirMemberDeclaration.isConst: Boolean
    get() = firIsConst

/**
 * Returns `true` if this member declaration has the `lateinit` modifier.
 */
val FirMemberDeclaration.isLateInit: Boolean
    get() = firIsLateInit

/**
 * Returns `true` if this member declaration has the `inner` modifier.
 */
val FirMemberDeclaration.isInner: Boolean
    get() = firIsInner

/**
 * Returns `true` if this class is `sealed`.
 */
val FirRegularClass.isSealed: Boolean
    get() = firIsSealed

/**
 * Returns `true` if this class is an `enum class`.
 */
val FirClass.isEnumClass: Boolean
    get() = firIsEnumClass

/**
 * Returns `true` if this declaration is an enum entry.
 */
val FirDeclaration.isEnumEntry: Boolean
    get() = this is FirEnumEntry || (this is FirClass && classKind == ClassKind.ENUM_ENTRY)

/**
 * Returns `true` if this class is an `annotation class`.
 */
val FirClass.isAnnotationClass: Boolean
    get() = classKind == ClassKind.ANNOTATION_CLASS

/**
 * Returns `true` if this class is an `interface`.
 */
val FirClass.isInterface: Boolean
    get() = firIsInterface

/**
 * Returns `true` if this class is a named `object` (including `companion object`).
 */
val FirClass.isObject: Boolean
    get() = classKind == ClassKind.OBJECT && this !is FirAnonymousObject

/**
 * Returns `true` if this declaration is an anonymous object (`object : ... { ... }`).
 */
val FirDeclaration.isAnonymousObject: Boolean
    get() = this is FirAnonymousObject

/**
 * Returns `true` if this declaration is declared locally inside a function or block.
 */
val FirDeclaration.isLocal: Boolean
    get() = firIsLocal

/**
 * Returns `true` if this declaration is declared at top level (not local and not nested in a class).
 */
val FirDeclaration.isTopLevel: Boolean
    get() = when (this) {
        is FirCallableDeclaration -> !isLocal && symbol.callableId?.classId == null
        is FirClassLikeDeclaration -> !isLocal && !symbol.classId.isNestedClass
        else -> false
    }

/**
 * Returns `true` if this callable declaration has an extension receiver parameter.
 */
val FirCallableDeclaration.isExtension: Boolean
    get() = firIsExtension

/**
 * Returns `true` if this function declares a body.
 */
val FirFunction.hasBody: Boolean
    get() = firHasBody

/**
 * Returns `true` if this function is a valid Kotlin `main` entry point (`fun main()` or `fun main(args: Array<String>)`).
 */
val FirNamedFunction.isMainFunction: Boolean
    get() {
        if (name.asString() != "main") return false
        if (receiverParameter != null) return false
        val returnType = returnTypeRef.coneTypeOrNull
        if (returnType != null && !returnType.isUnit) return false
        if (valueParameters.isEmpty()) return true
        if (valueParameters.size != 1) return false
        val paramType = valueParameters.single().returnTypeRef.coneTypeOrNull ?: return false
        if (paramType.classId != StandardClassIds.Array) return false
        val elementType = paramType.typeArguments.singleOrNull()?.type ?: return false
        return elementType.isString
    }

/**
 * Returns `true` if this function has the signature of `Any.equals(other: Any?): Boolean`.
 */
val FirNamedFunction.isEqualsFunction: Boolean
    get() {
        if (name.asString() != "equals") return false
        if (receiverParameter != null || valueParameters.size != 1) return false
        val paramType = valueParameters.single().returnTypeRef.coneTypeOrNull ?: return false
        val returnType = returnTypeRef.coneTypeOrNull
        return (paramType.isNullableAny || paramType.isAny) && (returnType == null || returnType.isBoolean)
    }

/**
 * Returns `true` if this function has the signature of `Any.hashCode(): Int`.
 */
val FirNamedFunction.isHashCodeFunction: Boolean
    get() {
        if (name.asString() != "hashCode") return false
        if (receiverParameter != null || valueParameters.isNotEmpty()) return false
        val returnType = returnTypeRef.coneTypeOrNull
        return returnType == null || returnType.isInt
    }

/**
 * Returns `true` if this function has the signature of `Any.toString(): String`.
 */
val FirNamedFunction.isToStringFunction: Boolean
    get() {
        if (name.asString() != "toString") return false
        if (receiverParameter != null || valueParameters.isNotEmpty()) return false
        val returnType = returnTypeRef.coneTypeOrNull
        return returnType == null || returnType.isString
    }

/**
 * Returns `true` if this member declaration has `public` declared visibility.
 */
val FirMemberDeclaration.isPublic: Boolean
    get() = firVisibility == Visibilities.Public

/**
 * Returns `true` if this member declaration has `private` declared visibility.
 */
val FirMemberDeclaration.isPrivate: Boolean
    get() = firVisibility == Visibilities.Private || firVisibility == Visibilities.PrivateToThis

/**
 * Returns `true` if this member declaration has `protected` declared visibility.
 */
val FirMemberDeclaration.isProtected: Boolean
    get() = firVisibility == Visibilities.Protected

/**
 * Returns `true` if this member declaration has `internal` declared visibility.
 */
val FirMemberDeclaration.isInternal: Boolean
    get() = firVisibility == Visibilities.Internal

/**
 * Returns the [EffectiveVisibility] of this member declaration, accounting for enclosing classes.
 */
val FirMemberDeclaration.effectiveVisibility: EffectiveVisibility
    get() = firEffectiveVisibility

/**
 * Returns `true` if this member declaration is part of the public API (non-local with public or protected
 * effective visibility).
 */
fun FirMemberDeclaration.isPublicApi(languageVersionSettings: LanguageVersionSettings): Boolean =
    !isLocal && firEffectiveVisibility.publicApi

/**
 * Returns `true` if this property uses a property delegate (`by ...`).
 */
val FirProperty.isPropertyWithDelegate: Boolean
    get() = delegate != null

/**
 * Returns `true` if this property is a `const val` or a `val` initialized directly with a literal expression.
 */
val FirProperty.isConstantValue: Boolean
    get() = isConst || (!isVar && initializer is FirLiteralExpression)

/**
 * Returns all annotations on this [FirAnnotationContainer] paired with their resolved fully qualified names.
 */
fun FirAnnotationContainer.annotationsWithFqNames(session: FirSession): List<Pair<FirAnnotation, String>> =
    annotations.mapNotNull { annotation ->
        val fqName = annotation.toAnnotationClassIdSafe(session)?.asFqNameString() ?: return@mapNotNull null
        annotation to fqName
    }

/**
 * Returns `true` if this [FirAnnotationContainer] has an annotation resolving to [fqName] in [session].
 */
fun FirAnnotationContainer.hasAnnotation(fqName: String, session: FirSession): Boolean =
    annotations.any { annotation ->
        annotation.toAnnotationClassIdSafe(session)?.asFqNameString() == fqName
    }

/**
 * Returns `true` if this [FirValueParameter] is declared with `vararg`.
 */
val FirValueParameter.isVarargParameter: Boolean
    get() = isVararg

/**
 * Returns `true` if the caught exception parameter name matches [regex].
 */
fun FirCatch.isAllowedExceptionName(regex: Regex): Boolean =
    parameter.name.asString().matches(regex)
