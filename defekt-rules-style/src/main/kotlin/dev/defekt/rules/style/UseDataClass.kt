package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isAbstract
import dev.defekt.fir.utils.isAnnotationClass
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isEnumClass
import dev.defekt.fir.utils.isExpect
import dev.defekt.fir.utils.isInner
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.isPropertyWithDelegate
import dev.defekt.fir.utils.isSealed
import dev.defekt.fir.utils.isValue
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.resolve.defaultType
import org.jetbrains.kotlin.fir.resolve.toRegularClassSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull

/**
 * Classes that simply hold data should be refactored into a `data class`. Data classes are specialized to hold data
 * and generate `hashCode`, `equals` and `toString` implementations as well.
 *
 * Read more about [data classes](https://kotlinlang.org/docs/data-classes.html)
 *
 * <noncompliant>
 * class DataClassCandidate(val i: Int) {
 *     val i2: Int = 0
 * }
 * </noncompliant>
 *
 * <compliant>
 * data class DataClass(val i: Int, val i2: Int)
 *
 * // classes with delegating interfaces are compliant
 * interface I
 * class B() : I
 * class A(val b: B) : I by b
 * </compliant>
 */
class UseDataClass(config: Config) :
    Rule(
        config,
        "Classes that do nothing but hold data should be replaced with a data class.",
    ) {

    @Configuration("allows to relax this rule in order to exclude classes that contains one (or more) vars")
    private val allowVars: Boolean by config(false)

    override fun visitRegularClass(regularClass: FirRegularClass) {
        checkClass(regularClass)
        super.visitRegularClass(regularClass)
    }

    // inspects declared members directly on the source class AST
    @OptIn(DirectDeclarationsAccess::class)
    private fun checkClass(klass: FirRegularClass) {
        if (isIncorrectClassType(klass) || hasOnlyPrivateConstructors(klass)) {
            return
        }
        if (!klass.isClosedForExtension() || !klass.onlyExtendsSimpleInterfaces()) {
            return
        }

        val allProperties = klass.declarations.filterIsInstance<FirProperty>()
        val constructorProperties = allProperties.filter {
            it.source?.kind == KtFakeSourceElementKind.PropertyFromParameter
        }
        val bodyProperties = allProperties.filter {
            it.source?.kind == KtRealSourceElementKind
        }
        val functions = klass.declarations
            .filterIsInstance<FirNamedFunction>()
            .filter { it.source?.kind == KtRealSourceElementKind }

        val primaryConstructor = klass.declarations
            .filterIsInstance<FirConstructor>()
            .firstOrNull { it.isPrimary && it.source?.kind == KtRealSourceElementKind }
        val primaryParams = primaryConstructor?.valueParameters.orEmpty()
        val primaryConstructorParameterTypes = primaryParams.map { param ->
            param.returnTypeRef.coneTypeOrNull ?: return
        }

        val classType = klass.symbol.defaultType()
        val containsOnlyDefaultFunctions = functions.all {
            isDefaultFunction(it, classType, primaryConstructorParameterTypes)
        }
        val containsPropertyOrPropertyParameters = bodyProperties.isNotEmpty() || constructorProperties.isNotEmpty()
        val containsVars = bodyProperties.any { it.isVar } || constructorProperties.any { it.isVar }
        val containsPropertyWithLogic = bodyProperties.any { it.hasLogic() }
        val containsNonPropertyParameter = primaryParams.size > constructorProperties.size
        val containsOnlyPropertyParameters = containsPropertyOrPropertyParameters && !containsNonPropertyParameter

        if (containsOnlyDefaultFunctions && !containsPropertyWithLogic && containsOnlyPropertyParameters) {
            if (allowVars && containsVars) {
                return
            }
            report(
                Finding(
                    Entity.atName(klass, fileContext),
                    "The class ${klass.name} defines no " +
                        "functionality and only holds data. Consider converting it to a data class.",
                ),
            )
        }
    }

    private fun FirRegularClass.isClosedForExtension(): Boolean = !isAbstract && !isOpen

    private fun FirRegularClass.onlyExtendsSimpleInterfaces(): Boolean {
        val tree = lightTree
        val classSource = source
        if (tree != null && classSource != null && classSource.kind == KtRealSourceElementKind) {
            val superTypeList = tree.firstChildOfType(classSource.lighterASTNode, KtNodeTypes.SUPER_TYPE_LIST)
            if (superTypeList != null &&
                tree.firstChildOfType(superTypeList, KtNodeTypes.DELEGATED_SUPER_TYPE_ENTRY) != null
            ) {
                return false
            }
        }
        val explicitSuperTypes = superTypeRefs.filter { it.source?.kind == KtRealSourceElementKind }
        return explicitSuperTypes.all { superTypeRef ->
            superTypeRef.coneTypeOrNull?.toRegularClassSymbol(session)?.classKind == ClassKind.INTERFACE
        }
    }

    private fun isIncorrectClassType(klass: FirRegularClass): Boolean =
        klass.isData ||
            klass.isEnumClass ||
            klass.isAnnotationClass ||
            klass.isSealed ||
            klass.isValue ||
            klass.isInner ||
            klass.isExpect ||
            klass.isInterface ||
            klass.isObject

    // inspects declared constructors directly on the source class AST
    @OptIn(DirectDeclarationsAccess::class)
    private fun hasOnlyPrivateConstructors(klass: FirRegularClass): Boolean {
        val constructors = klass.declarations.filterIsInstance<FirConstructor>()
        val primaryConstructor = constructors.firstOrNull {
            it.isPrimary && it.source?.kind == KtRealSourceElementKind
        }
        val secondaryConstructors = constructors.filter { !it.isPrimary }
        return (primaryConstructor == null || primaryConstructor.isPrivate) &&
            secondaryConstructors.all { it.isPrivate }
    }

    // a delegated property, custom getter, or custom setter with a body holds logic rather than data
    private fun FirProperty.hasLogic(): Boolean =
        isPropertyWithDelegate ||
            getter?.source?.kind == KtRealSourceElementKind ||
            (setter?.source?.kind == KtRealSourceElementKind && setter?.body != null)

    private fun isDefaultFunction(
        function: FirNamedFunction,
        classType: ConeKotlinType,
        primaryConstructorParameterTypes: List<ConeKotlinType>,
    ): Boolean =
        when (function.name.asString()) {
            !in DEFAULT_FUNCTION_NAMES -> false

            "copy" -> {
                val returnType = function.returnTypeRef.coneTypeOrNull ?: return false
                val parameterTypes = function.valueParameters.map {
                    it.returnTypeRef.coneTypeOrNull ?: return false
                }
                returnType == classType &&
                    parameterTypes.size == primaryConstructorParameterTypes.size &&
                    parameterTypes.zip(primaryConstructorParameterTypes).all { it.first == it.second }
            }

            else -> true
        }

    private companion object {
        private val DEFAULT_FUNCTION_NAMES = hashSetOf("hashCode", "equals", "toString", "copy")
    }
}
