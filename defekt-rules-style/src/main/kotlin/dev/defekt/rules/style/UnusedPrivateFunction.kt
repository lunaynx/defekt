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
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isPrivate
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.unwrapFakeOverrides
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Reports unused private functions.
 *
 * If these private functions are unused they should be removed. Otherwise, this dead code
 * can lead to confusion and potential bugs.
 */
@ActiveByDefault(since = "1.16.0")
@Alias("unused")
class UnusedPrivateFunction(config: Config) :
    Rule(
        config,
        "Private function is unused and should be removed.",
    ) {

    @Configuration("unused private function names matching this regex are ignored")
    private val allowedNames: Regex by config("", String::toRegex)

    override fun visit(root: FirFile) {
        val visitor = UnusedFunctionVisitor(allowedNames, fileContext)
        root.accept(visitor)
        visitor.getUnusedReports().forEach(::report)
    }
}

private class UnusedFunctionVisitor(
    private val allowedNames: Regex,
    private val fileContext: DefektFileContext,
) : FirVisitorVoid() {

    private val enclosingClasses = ArrayDeque<FirRegularClass>()
    private val privateFunctions = mutableListOf<FirNamedFunction>()
    private val usedFunctions = hashSetOf<FirNamedFunctionSymbol>()

    fun getUnusedReports(): List<Finding> =
        privateFunctions
            .filter { it.symbol !in usedFunctions }
            .map { function ->
                Finding(
                    entity = Entity.atName(function, fileContext),
                    message = "Private function `${function.name.asString()}` is unused.",
                )
            }

    override fun visitElement(element: FirElement) {
        if (element is FirResolvedNamedReference) {
            val symbol = (element.resolvedSymbol as? FirNamedFunctionSymbol)?.unwrapFakeOverrides()
            if (symbol != null) {
                val _ = usedFunctions.add(symbol)
            }
        }
        element.acceptChildren(this)
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        regularClass.acceptChildren(this)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.source?.kind == KtRealSourceElementKind &&
            !namedFunction.isLocal &&
            namedFunction.isPrivate &&
            enclosingClasses.lastOrNull()?.isInterface != true &&
            !allowedNames.matches(namedFunction.name.asString())
        ) {
            val _ = privateFunctions.add(namedFunction)
        }
        namedFunction.acceptChildren(this)
    }
}
