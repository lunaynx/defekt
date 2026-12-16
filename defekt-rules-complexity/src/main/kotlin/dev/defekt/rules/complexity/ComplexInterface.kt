package dev.defekt.rules.complexity

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isCompanion
import dev.defekt.fir.utils.isExtension
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirMemberDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Complex interfaces which contain too many functions and/or properties indicate that this interface is handling too
 * many things at once. Interfaces should follow the single-responsibility principle to also encourage implementations
 * of this interface to not handle too many things at once.
 *
 * Large interfaces should be split into smaller interfaces which have a clear responsibility and are easier
 * to understand and implement.
 */
class ComplexInterface(config: Config) :
    Rule(
        config,
        "An interface contains too many functions and properties. " +
            "Large classes tend to handle many things at once. " +
            "An interface should have one responsibility. " +
            "Split up large interfaces into smaller ones that are easier to understand.",
    ) {

    @Configuration("The amount of allowed definitions in an interface.")
    private val allowedDefinitions: Int by config(defaultValue = 10)

    @Configuration("whether static declarations should be included")
    private val includeStaticDeclarations: Boolean by config(defaultValue = false)

    @Configuration("whether private declarations should be included")
    private val includePrivateDeclarations: Boolean by config(defaultValue = false)

    @Configuration("ignore overloaded methods - only count once")
    private val ignoreOverloaded: Boolean by config(defaultValue = false)

    // inspects direct source declarations of the interface and its companion object
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isInterface) {
            var size = calculateMembers(regularClass)
            if (includeStaticDeclarations) {
                val companion = regularClass.declarations
                    .filterIsInstance<FirRegularClass>()
                    .firstOrNull { it.isCompanion }
                if (companion != null) {
                    size += calculateMembers(companion)
                }
            }
            if (size > allowedDefinitions) {
                report(
                    Finding(
                        Entity.atName(regularClass, fileContext),
                        "The interface ${regularClass.name} is too complex. Consider splitting it up.",
                    ),
                )
            }
        }
        super.visitRegularClass(regularClass)
    }

    // inspects direct source declarations of the interface or companion object
    @OptIn(DirectDeclarationsAccess::class)
    private fun calculateMembers(klass: FirRegularClass): Int {
        val declarations = klass.declarations
            .filterIsInstance<FirMemberDeclaration>()
            .filter { it.source?.kind == KtRealSourceElementKind }
            .filter { includePrivateDeclarations || !it.isPrivate }

        val propertyCount = declarations.count { it is FirProperty }
        val functions = declarations.filterIsInstance<FirNamedFunction>()
        val functionCount = if (ignoreOverloaded) {
            functions.distinctBy { function ->
                val receiver = function.receiverParameter?.typeRef?.let { lightTree?.sourceTextOf(it)?.trim() }
                if (function.isExtension && receiver != null) {
                    "$receiver.${function.name}"
                } else {
                    function.name.asString()
                }
            }.size
        } else {
            functions.size
        }
        return propertyCount + functionCount
    }
}
