package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.LightTreeContext
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isAbstract
import dev.defekt.fir.utils.isActual
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isExpect
import dev.defekt.fir.utils.isExternal
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isMainFunction
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isOperator
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isProtected
import dev.defekt.fir.utils.isValue
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.declarations.FirValueParameterKind
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.lexer.KtTokens

/**
 * An unused parameter can be removed to simplify the signature of the function.
 *
 * <noncompliant>
 * fun foo(unused: String) {
 *     println()
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(used: String) {
 *     println(used)
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.23.0")
@Alias("UNUSED_PARAMETER", "unused")
class UnusedParameter(config: Config) :
    Rule(config, "Function parameter is unused and should be removed.") {

    @Configuration("unused parameter names matching this regex are ignored")
    private val allowedNames: Regex by config("ignored|expected", String::toRegex)

    override fun visit(root: FirFile) {
        // declaration and usage need separate traversals because a parameter can be referenced
        // inside nested declarations that are themselves allowed to have unused parameters
        val declarations = ParameterDeclarationVisitor(allowedNames, lightTree)
        root.accept(declarations)
        val usages = ParameterUsageVisitor()
        root.accept(usages)

        for ((symbol, parameter) in declarations.candidates) {
            if (symbol !in usages.usedParameters) {
                report(
                    Finding(
                        Entity.atName(parameter, fileContext),
                        "Function parameter `${parameter.name.asString()}` is unused.",
                    ),
                )
            }
        }
    }
}

private class ParameterDeclarationVisitor(
    private val allowedNames: Regex,
    private val lightTree: LightTreeContext?,
) : FirVisitorVoid() {

    val candidates: MutableMap<FirValueParameterSymbol, FirValueParameter> = linkedMapOf()
    private val classStack = ArrayDeque<FirRegularClass>()

    override fun visitElement(element: FirElement) {
        element.acceptChildren(this)
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isExpect || regularClass.isInterface || regularClass.isExternal) {
            return
        }
        classStack.addLast(regularClass)
        try {
            regularClass.acceptChildren(this)
        } finally {
            val _ = classStack.removeLast()
        }
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.source?.kind != KtRealSourceElementKind) return
        if (namedFunction.isAllowedToHaveUnusedParameters()) return

        collectParameters(namedFunction.valueParameters)
        namedFunction.acceptChildren(this)
    }

    override fun visitConstructor(constructor: FirConstructor) {
        if (constructor.source?.kind != KtRealSourceElementKind) return
        val enclosingClass = classStack.lastOrNull()
        if (!constructor.isAllowedToHaveUnusedParameters(enclosingClass)) {
            val params = if (constructor.isPrimary) {
                // a parameter declared with `val` or `var` is a property owned by UnusedPrivateProperty
                constructor.valueParameters.filterNot { it.isPropertyParameter() }
            } else {
                constructor.valueParameters
            }
            collectParameters(params)
        }
        constructor.acceptChildren(this)
    }

    private fun collectParameters(parameters: List<FirValueParameter>) {
        for (parameter in parameters) {
            if (parameter.source?.kind != KtRealSourceElementKind) continue
            if (parameter.valueParameterKind != FirValueParameterKind.Regular) continue
            if (allowedNames.matches(parameter.name.asString())) continue
            candidates[parameter.symbol] = parameter
        }
    }

    private fun FirValueParameter.isPropertyParameter(): Boolean {
        val node = source?.lighterASTNode
        if (lightTree != null && node != null) {
            return lightTree.firstChildOfType(node, KtTokens.VAL_KEYWORD) != null ||
                lightTree.firstChildOfType(node, KtTokens.VAR_KEYWORD) != null
        }
        return false
    }

    private fun FirConstructor.isAllowedToHaveUnusedParameters(enclosingClass: FirRegularClass?): Boolean {
        if (isActual) return true
        if (enclosingClass == null) return false
        return enclosingClass.isData || enclosingClass.isValue
    }

    private fun FirNamedFunction.isAllowedToHaveUnusedParameters(): Boolean =
        isAbstract ||
            isOpen ||
            isOverride ||
            isOperator ||
            isMainFunction ||
            isExternal ||
            isExpect ||
            isActual ||
            isProtected
}

private class ParameterUsageVisitor : FirVisitorVoid() {

    val usedParameters: MutableSet<FirValueParameterSymbol> = mutableSetOf()

    override fun visitElement(element: FirElement) {
        element.acceptChildren(this)
    }

    override fun visitResolvedNamedReference(resolvedNamedReference: FirResolvedNamedReference) {
        val symbol = resolvedNamedReference.resolvedSymbol as? FirValueParameterSymbol
        if (symbol != null) {
            val _ = usedParameters.add(symbol)
        }
        resolvedNamedReference.acceptChildren(this)
    }
}
