package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.DefektFileContext
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isLocal
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * An unused variable can be removed to simplify the source file.
 *
 * <noncompliant>
 * fun foo() {
 *     val unused = "unused"
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     val used = "used"
 *     println(used)
 * }
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
@Alias("UNUSED_VARIABLE", "unused")
class UnusedVariable(config: Config) :
    Rule(
        config,
        "Variable is unused and should be removed.",
    ) {

    @Configuration("unused variables names matching this regex are ignored")
    private val allowedNames: Regex by config(
        "ignored|_",
        String::toRegex,
    )

    override fun visit(root: FirFile) {
        val visitor = UnusedVariableVisitor(allowedNames, fileContext)
        root.accept(visitor)
        visitor.getUnusedReports().forEach(::report)
    }
}

private class UnusedVariableVisitor(
    private val allowedNames: Regex,
    private val fileContext: DefektFileContext,
) : FirVisitorVoid() {

    private val variables = linkedMapOf<FirPropertySymbol, FirProperty>()
    private val usedVariables = hashSetOf<FirPropertySymbol>()
    private val catchParameters = hashSetOf<FirPropertySymbol>()

    fun getUnusedReports(): List<Finding> =
        variables
            .filterKeys { it !in usedVariables && it !in catchParameters }
            .values
            .filter { !allowedNames.matches(it.name.asString()) }
            .map { property ->
                Finding(
                    entity = Entity.atName(property, fileContext),
                    message = "Variable `${property.name.asString()}` is unused.",
                )
            }

    override fun visitElement(element: FirElement) {
        if (element is FirResolvedNamedReference) {
            val symbol = element.resolvedSymbol as? FirPropertySymbol
            if (symbol != null) {
                val _ = usedVariables.add(symbol)
            }
        }
        element.acceptChildren(this)
    }

    override fun visitCatch(catch: FirCatch) {
        val _ = catchParameters.add(catch.parameter.symbol)
        catch.acceptChildren(this)
    }

    override fun visitProperty(property: FirProperty) {
        if (property.isLocal &&
            property.source?.kind == KtRealSourceElementKind &&
            !property.name.isSpecial
        ) {
            variables[property.symbol] = property
        }
        property.acceptChildren(this)
    }
}
