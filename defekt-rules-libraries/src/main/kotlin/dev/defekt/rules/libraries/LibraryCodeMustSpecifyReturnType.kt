package dev.defekt.rules.libraries

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.hasBody
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isPublicApi
import dev.defekt.fir.utils.isUnit
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.types.coneType

/**
 * Functions/properties exposed as public APIs of a library should have an explicit return type.
 * Inferred return type can easily be changed by mistake which may lead to breaking changes.
 *
 * See also: [Kotlin 1.4 Explicit API](https://kotlinlang.org/docs/whatsnew14.html#explicit-api-mode-for-library-authors)
 *
 * <noncompliant>
 * // code from a library
 * val strs = listOf("foo, bar")
 * fun bar() = 5
 * class Parser {
 *      fun parse() = ...
 * }
 * </noncompliant>
 *
 * <compliant>
 * // code from a library
 * val strs: List<String> = listOf("foo, bar")
 * fun bar(): Int = 5
 *
 * class Parser {
 *      fun parse(): ParsingResult = ...
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class LibraryCodeMustSpecifyReturnType(config: Config) :
    Rule(
        config,
        "Library functions/properties should have an explicit return type. " +
            "Inferred return types can easily be changed by mistake which may lead to breaking changes.",
    ) {

    @Configuration("if functions with `Unit` return type should be allowed without return type declaration")
    private val allowOmitUnit: Boolean by config(false)

    override fun visitProperty(property: FirProperty) {
        checkProperty(property)
        super.visitProperty(property)
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        checkFunction(namedFunction)
        super.visitNamedFunction(namedFunction)
    }

    private fun checkProperty(property: FirProperty) {
        if (property.returnTypeRef.source?.kind == KtRealSourceElementKind) return
        if (property.isLocal || !property.isPublicApi(languageVersionSettings)) return
        report(
            Finding(
                Entity.atName(property, fileContext),
                "Library function '${property.name}' without explicit return type.",
            ),
        )
    }

    private fun checkFunction(function: FirNamedFunction) {
        if (function.returnTypeRef.source?.kind == KtRealSourceElementKind) return
        if (function.isLocal || !function.hasBody) return
        val body = function.body ?: return
        if (body.source?.elementType == KtNodeTypes.BLOCK) return
        val singleResult = (body.statements.singleOrNull() as? FirReturnExpression)?.result
        val bodyText = (singleResult ?: body).let { lightTree?.sourceTextOf(it)?.trim() }
        if (bodyText == "Unit") return
        if (allowOmitUnit && function.returnTypeRef.coneType.isUnit(session)) return
        if (!function.isPublicApi(languageVersionSettings)) return
        report(
            Finding(
                Entity.atName(function, fileContext),
                "Library function '${function.name}' without explicit return type.",
            ),
        )
    }
}
