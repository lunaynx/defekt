package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirGetClassCall
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.fir.types.FirFunctionTypeRef
import org.jetbrains.kotlin.fir.types.FirResolvedTypeRef
import org.jetbrains.kotlin.fir.types.FirTypeProjectionWithVariance
import org.jetbrains.kotlin.fir.types.FirTypeRef
import org.jetbrains.kotlin.fir.types.FirUserTypeRef
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name

/**
 * This rule detects usages of `Void` and reports them as forbidden.
 * The Kotlin type `Unit` should be used instead. This type corresponds to the `Void` class in Java
 * and has only one value - the `Unit` object.
 *
 * <noncompliant>
 * runnable: () -> Void
 * var aVoid: Void? = null
 * </noncompliant>
 *
 * <compliant>
 * runnable: () -> Unit
 * Void::class
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class ForbiddenVoid(config: Config) :
    Rule(
        config,
        "`Unit` should be used instead of `Void`.",
    ) {

    @Configuration("ignores void types in signatures of overridden functions")
    private val ignoreOverridden: Boolean by config(false)

    @Configuration("ignore void types as generic arguments")
    private val ignoreUsageInGenerics: Boolean by config(false)

    private var inOverriddenSignature: Boolean = false
    private var inGenericArgument: Boolean = false
    private val reportedOffsets: MutableSet<Int> = mutableSetOf()

    override fun preVisit(root: FirFile) {
        inOverriddenSignature = false
        inGenericArgument = false
        reportedOffsets.clear()
    }

    override fun visitGetClassCall(getClassCall: FirGetClassCall) {
        // Void::class is explicitly allowed
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        val isOverridden = ignoreOverridden && namedFunction.isOverride
        if (isOverridden) {
            val previous = inOverriddenSignature
            inOverriddenSignature = true
            namedFunction.returnTypeRef.accept(this)
            namedFunction.receiverParameter?.accept(this)
            namedFunction.valueParameters.forEach { it.accept(this) }
            inOverriddenSignature = previous
            namedFunction.typeParameters.forEach { it.accept(this) }
            namedFunction.annotations.forEach { it.accept(this) }
            namedFunction.body?.accept(this)
        } else {
            super.visitNamedFunction(namedFunction)
        }
    }

    override fun visitTypeProjectionWithVariance(typeProjectionWithVariance: FirTypeProjectionWithVariance) {
        val previous = inGenericArgument
        inGenericArgument = true
        super.visitTypeProjectionWithVariance(typeProjectionWithVariance)
        inGenericArgument = previous
    }

    override fun visitResolvedTypeRef(resolvedTypeRef: FirResolvedTypeRef) {
        val source = resolvedTypeRef.source
        if (source != null && source.kind is KtRealSourceElementKind) {
            checkTypeRef(resolvedTypeRef.delegatedTypeRef, resolvedTypeRef.coneType, resolvedTypeRef, inGenericArgument)
        }
        super.visitResolvedTypeRef(resolvedTypeRef)
    }

    private fun checkTypeRef(
        syntaxRef: FirTypeRef?,
        coneType: ConeKotlinType,
        fallbackRef: FirTypeRef,
        isGenericArg: Boolean,
    ) {
        when (syntaxRef) {
            is FirUserTypeRef -> {
                if (coneType.classId == VOID_CLASS_ID) {
                    reportIfAllowed(syntaxRef, isGenericArg)
                }
                val syntaxArgs = syntaxRef.qualifier.flatMap { it.typeArgumentList.typeArguments }
                val coneArgs = coneType.typeArguments
                val count = minOf(syntaxArgs.size, coneArgs.size)
                for (index in 0 until count) {
                    val syntaxArg = syntaxArgs[index] as? FirTypeProjectionWithVariance ?: continue
                    val coneArgType = coneArgs[index].type ?: continue
                    checkTypeRef(syntaxArg.typeRef, coneArgType, syntaxArg.typeRef, isGenericArg = true)
                }
            }

            is FirFunctionTypeRef -> {
                val coneArgs = coneType.typeArguments
                var argIndex = 0
                val receiverRef = syntaxRef.receiverTypeRef
                if (receiverRef != null && argIndex < coneArgs.size) {
                    coneArgs[argIndex].type?.let {
                        checkTypeRef(receiverRef, it, receiverRef, isGenericArg)
                    }
                    argIndex++
                }
                for (param in syntaxRef.parameters) {
                    if (argIndex < coneArgs.size) {
                        coneArgs[argIndex].type?.let {
                            checkTypeRef(param.returnTypeRef, it, param.returnTypeRef, isGenericArg)
                        }
                        argIndex++
                    }
                }
                if (argIndex < coneArgs.size) {
                    coneArgs[argIndex].type?.let {
                        checkTypeRef(syntaxRef.returnTypeRef, it, syntaxRef.returnTypeRef, isGenericArg)
                    }
                }
            }

            is FirResolvedTypeRef -> {
                checkTypeRef(syntaxRef.delegatedTypeRef, syntaxRef.coneType, syntaxRef, isGenericArg)
            }

            else -> {
                if (coneType.classId == VOID_CLASS_ID) {
                    reportIfAllowed(fallbackRef, isGenericArg)
                }
            }
        }
    }

    private fun reportIfAllowed(typeRef: FirTypeRef, isGenericArg: Boolean) {
        if (inOverriddenSignature) return
        if (ignoreUsageInGenerics && isGenericArg) return
        val source = typeRef.source ?: return
        if (source.kind !is KtRealSourceElementKind) return
        if (!reportedOffsets.add(source.startOffset)) return
        report(Finding(Entity.from(typeRef, fileContext), message = "'Void' should be replaced with 'Unit'."))
    }

    companion object {
        private val VOID_CLASS_ID = ClassId(FqName("java.lang"), Name.identifier("Void"))
    }
}
