package dev.defekt.rules.complexity

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isEnumClass
import dev.defekt.fir.utils.isEnumEntry
import dev.defekt.fir.utils.isExtension
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirEnumEntry
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirAnonymousObjectExpression

/**
 * This rule reports methods which are overloaded often.
 * Method overloading tightly couples these methods together which might make the code harder to understand.
 *
 * Refactor these methods and try to use optional parameters instead to prevent some of the overloading.
 */
class MethodOverloading(config: Config) :
    Rule(
        config,
        "Methods which are overloaded often might be harder to maintain. " +
            "Furthermore, these methods are tightly coupled. " +
            "Refactor these methods and try to use optional parameters.",
    ) {

    @Configuration("The allowed number of overloads for a method.")
    private val allowedOverloads: Int by config(defaultValue = 6)

    // inspects direct top-level source declarations of the file
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitFile(file: FirFile) {
        val methods = HashMap<String, Int>()
        for (decl in file.declarations) {
            if (decl is FirNamedFunction && decl.source?.kind == KtRealSourceElementKind) {
                recordMethod(decl, methods)
            }
        }
        reportIfAllowedNumberExceeded(methods, Entity.from(file, fileContext))
        super.visitFile(file)
    }

    // inspects direct source declarations of classes and enum entries
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitRegularClass(regularClass: FirRegularClass) {
        val methods = HashMap<String, Int>()
        for (decl in regularClass.declarations) {
            if (decl is FirNamedFunction && decl.source?.kind == KtRealSourceElementKind) {
                recordMethod(decl, methods)
            }
        }
        if (regularClass.isEnumClass) {
            for (entry in regularClass.declarations.filterIsInstance<FirEnumEntry>()) {
                val entryObject = (entry.initializer as? FirAnonymousObjectExpression)?.anonymousObject ?: continue
                for (decl in entryObject.declarations) {
                    if (decl is FirNamedFunction &&
                        decl.source?.kind == KtRealSourceElementKind &&
                        !decl.isOverride
                    ) {
                        recordMethod(decl, methods)
                    }
                }
            }
        }
        reportIfAllowedNumberExceeded(methods, Entity.atName(regularClass, fileContext))
        super.visitRegularClass(regularClass)
    }

    // inspects direct source declarations of anonymous objects
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        if (!anonymousObject.isEnumEntry) {
            val methods = HashMap<String, Int>()
            for (decl in anonymousObject.declarations) {
                if (decl is FirNamedFunction && decl.source?.kind == KtRealSourceElementKind) {
                    recordMethod(decl, methods)
                }
            }
            reportIfAllowedNumberExceeded(methods, Entity.from(anonymousObject, fileContext))
        }
        super.visitAnonymousObject(anonymousObject)
    }

    private fun recordMethod(function: FirNamedFunction, methods: MutableMap<String, Int>) {
        var name = function.name.asString()
        val receiver = function.receiverParameter?.typeRef?.let { lightTree?.sourceTextOf(it)?.trim() }
        if (function.isExtension && receiver != null) {
            name = "$receiver.$name"
        }
        methods[name] = methods.getOrDefault(name, 0) + 1
    }

    private fun reportIfAllowedNumberExceeded(methods: Map<String, Int>, entity: Entity) {
        for ((name, value) in methods.filterValues { it > allowedOverloads }) {
            report(
                Finding(
                    entity,
                    message = "The method '$name' is overloaded $value times.",
                ),
            )
        }
    }
}
