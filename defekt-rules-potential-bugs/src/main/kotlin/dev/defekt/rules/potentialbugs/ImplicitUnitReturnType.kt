package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isPublicApi
import dev.defekt.fir.utils.isUnit
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirSingleExpressionBlock
import org.jetbrains.kotlin.fir.types.coneTypeOrNull

/**
 * Functions using expression statements have an implicit return type.
 * Changing the type of the expression accidentally, changes the functions return type.
 * This may lead to backward incompatibility.
 * Use a block statement to make clear this function will never return a value.
 *
 * Only functions that are part of the public API are reported, as the implicit return type
 * is only relevant there. Private, internal and local functions are not reported.
 *
 * <noncompliant>
 * fun errorProneUnit() = println("Hello Unit")
 * fun errorProneUnitWithParam(param: String) = param.run { println(this) }
 * fun String.errorProneUnitWithReceiver() = run { println(this) }
 * </noncompliant>
 *
 * <compliant>
 * fun blockStatementUnit() {
 *     // code
 * }
 *
 * // explicit Unit is compliant by default; can be configured to enforce block statement
 * fun safeUnitReturn(): Unit = println("Hello Unit")
 *
 * // private, internal and local functions are not reported
 * private fun privateUnit() = println("Hello Unit")
 * </compliant>
 */
class ImplicitUnitReturnType(config: Config) :
    Rule(
        config,
        "Functions using expression statements have an implicit return type. " +
            "Changing the type of the expression accidentally, changes the function return type. " +
            "This may lead to backward incompatibility. " +
            "Use a block statement to make clear this function will never return a value."
    ) {

    @Configuration("if functions with explicit `Unit` return type should be allowed")
    private val allowExplicitReturnType: Boolean by config(true)

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        super.visitNamedFunction(namedFunction)

        if (namedFunction.source?.kind != KtRealSourceElementKind) return
        if (!namedFunction.isPublicApi(languageVersionSettings)) return

        val body = namedFunction.body as? FirSingleExpressionBlock ?: return

        val hasDeclaredReturnType = namedFunction.returnTypeRef.source?.kind == KtRealSourceElementKind
        if (allowExplicitReturnType && hasDeclaredReturnType) return

        val returnedExpr = (body.statements.singleOrNull() as? FirReturnExpression)?.result
        if (returnedExpr != null && lightTree?.sourceTextOf(returnedExpr) == "Unit") return

        val returnType = namedFunction.returnTypeRef.coneTypeOrNull ?: return
        if (!returnType.isUnit(session)) return

        val message = buildString {
            append("'${namedFunction.name.asString()}' has the implicit return type `Unit`.")
            append(" Prefer using a block statement")
            if (allowExplicitReturnType) {
                append(" or specify the return type explicitly")
            }
            append('.')
        }
        report(Finding(Entity.atName(namedFunction, fileContext), message))
    }
}
