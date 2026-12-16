package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isAnonymousObject
import dev.defekt.fir.utils.isInner
import dev.defekt.fir.utils.isObject
import dev.defekt.rules.naming.util.rawIdentifierText
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.references.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.Name

/**
 * Disallows shadowing variable declarations.
 * Shadowing makes it impossible to access a variable with the same name in the scope
 * except of underscore lambda parameters for unused variables.
 *
 * <noncompliant>
 * fun test(i: Int, j: Int, k: Int) {
 *     val i = 1
 *     val (j, _) = 1 to 2
 *     listOf(1).map { k -> println(k) }
 *     listOf(1).forEach {
 *         listOf(2).forEach {
 *         }
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun test(i: Int, j: Int, k: Int) {
 *     val x = 1
 *     val (y, _) = 1 to 2
 *     listOf(1).map { z -> println(z) }
 *     listOf(1).forEach {
 *         listOf(2).forEach { x ->
 *         }
 *     }
 *     listOf(1).map { _ -> println("_") }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class NoNameShadowing(config: Config) :
    Rule(config, "Disallow shadowing variable declarations.") {

    private val ancestors = ArrayDeque<FirElement>()

    override fun preVisit(root: FirFile) {
        ancestors.clear()
    }

    override fun visitElement(element: FirElement) {
        ancestors.addLast(element)
        try {
            super.visitElement(element)
        } finally {
            val _ = ancestors.removeLast()
        }
    }

    override fun visitProperty(property: FirProperty) {
        if (property.source?.kind is KtRealSourceElementKind && !property.name.isSpecial) {
            checkNameShadowing(
                declaration = property,
                declarationName = property.rawIdentifierText(lightTree) ?: property.name.asString(),
                searchEndIndex = ancestors.lastIndex,
            )
        }
        super.visitProperty(property)
    }

    override fun visitValueParameter(valueParameter: FirValueParameter) {
        if (valueParameter.source?.kind is KtRealSourceElementKind && !valueParameter.name.isSpecial) {
            val ownerIndex = ancestors.indexOfLast { it is FirFunction }
            if (ownerIndex >= 0) {
                val owner = ancestors[ownerIndex]
                val searchEndIndex = if (owner is FirConstructor && owner.isPrimary) {
                    val classIndex = ancestors.subList(0, ownerIndex).indexOfLast { it is FirRegularClass }
                    if (classIndex >= 0) classIndex - 1 else ownerIndex - 1
                } else {
                    ownerIndex - 1
                }
                checkNameShadowing(
                    declaration = valueParameter,
                    declarationName = valueParameter.rawIdentifierText(lightTree) ?: valueParameter.name.asString(),
                    searchEndIndex = searchEndIndex,
                )
            }
        }
        super.visitValueParameter(valueParameter)
    }

    override fun visitAnonymousFunction(anonymousFunction: FirAnonymousFunction) {
        if (anonymousFunction.isLambda &&
            anonymousFunction.hasImplicitParameterReference() &&
            hasParentImplicitParameterLambda()
        ) {
            report(Finding(Entity.from(anonymousFunction, fileContext), "Name shadowed: implicit lambda parameter 'it'"))
        }
        super.visitAnonymousFunction(anonymousFunction)
    }

    private fun checkNameShadowing(
        declaration: FirDeclaration,
        declarationName: String,
        searchEndIndex: Int,
    ) {
        if (declarationName == "_" || searchEndIndex < 0) {
            return
        }

        val accessible = accessibleClasses()
        val inClassInitializer = ancestors.any { it is FirAnonymousInitializer }
        val nearestClass = ancestors.lastOrNull { it is FirRegularClass && !it.isObject }

        for (index in searchEndIndex downTo 0) {
            val parent = ancestors[index]
            if (!isParentAccessible(parent, index, accessible)) {
                continue
            }
            val shadowed = when (parent) {
                is FirRegularClass -> {
                    !parent.isObject &&
                        inClassInitializer &&
                        nearestClass === parent &&
                        parent.primaryConstructorParameters().any { it.name.asString() == declarationName }
                }

                is FirAnonymousFunction -> {
                    if (parent.isLambda) {
                        val explicitParams = parent.explicitParameters()
                        if (explicitParams.isNotEmpty()) {
                            explicitParams.any { it.name.asString() == declarationName }
                        } else {
                            parent.implicitItParameter() != null && declarationName == IMPLICIT_IT_NAME
                        }
                    } else {
                        parent.valueParameters.any { !it.name.isSpecial && it.name.asString() == declarationName }
                    }
                }

                is FirFunction -> {
                    parent.valueParameters.any { !it.name.isSpecial && it.name.asString() == declarationName }
                }

                else -> false
            }

            if (shadowed) {
                report(Finding(Entity.atName(declaration, fileContext), "Name shadowed: $declarationName"))
                return
            }
        }
    }

    private fun accessibleClasses(): List<FirClass> {
        val classAncestors = ancestors.filterIsInstance<FirClass>()
        val nearest = classAncestors.lastOrNull() ?: return emptyList()
        return if (nearest is FirRegularClass && !nearest.isObject) {
            buildList {
                var index = classAncestors.lastIndex
                while (index >= 0) {
                    val current = classAncestors[index]
                    add(current)
                    if (current is FirRegularClass && current.isInner) {
                        index--
                    } else {
                        break
                    }
                }
            }
        } else {
            classAncestors.filter { it.isObject || it.isAnonymousObject }
        }
    }

    private fun isParentAccessible(parent: FirElement, parentIndex: Int, accessible: List<FirClass>): Boolean {
        val parentClass = if (parent is FirClass) {
            parent
        } else {
            ancestors.subList(0, parentIndex).lastOrNull { it is FirClass } as? FirClass
        }
        return (parentClass == null && accessible.isEmpty()) || (parentClass != null && parentClass in accessible)
    }

    private fun hasParentImplicitParameterLambda(): Boolean {
        val parentLambda = ancestors.lastOrNull { it is FirAnonymousFunction && it.isLambda } as? FirAnonymousFunction
            ?: return false
        return parentLambda.implicitItParameter() != null
    }

    // read the primary constructor declared directly on this class
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirRegularClass.primaryConstructorParameters(): List<FirValueParameter> =
        declarations.filterIsInstance<FirConstructor>().firstOrNull { it.isPrimary }?.valueParameters.orEmpty()

    private fun FirAnonymousFunction.explicitParameters(): List<FirValueParameter> =
        valueParameters.filter { it.source?.kind is KtRealSourceElementKind && !it.name.isSpecial }

    private fun FirAnonymousFunction.implicitItParameter(): FirValueParameter? =
        valueParameters.singleOrNull()?.takeIf {
            it.source?.kind !is KtRealSourceElementKind && it.name.asString() == IMPLICIT_IT_NAME
        }

    private fun FirAnonymousFunction.hasImplicitParameterReference(): Boolean {
        val itSymbol = implicitItParameter()?.symbol ?: return false
        var referenced = false
        body?.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (referenced) return
                    element.acceptChildren(this)
                }

                override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                    if (propertyAccessExpression.calleeReference.toResolvedCallableSymbol() == itSymbol) {
                        referenced = true
                        return
                    }
                    super.visitPropertyAccessExpression(propertyAccessExpression)
                }
            },
        )
        return referenced
    }

    companion object {
        private val IMPLICIT_IT_NAME = Name.identifier("it").asString()
    }
}
