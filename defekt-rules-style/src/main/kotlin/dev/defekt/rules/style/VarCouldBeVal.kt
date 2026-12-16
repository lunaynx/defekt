package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isLateInit
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirAnonymousObjectExpression
import org.jetbrains.kotlin.fir.expressions.FirAugmentedAssignment
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirDesugaredAssignmentValueReferenceExpression
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirIncrementDecrementExpression
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirVariableAssignment
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.references.FirErrorNamedReference
import org.jetbrains.kotlin.fir.references.FirResolvedNamedReference
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.unwrapFakeOverrides
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Reports var declarations (both local variables and private class properties) that could be val,
 * as they are not re-assigned. Val declarations are assign-once (read-only), which makes understanding
 * the current state easier.
 *
 * <noncompliant>
 * fun example() {
 *     var i = 1 // violation: this variable is never re-assigned
 *     val j = i + 1
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun example() {
 *     val i = 1
 *     val j = i + 1
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
@Alias("CanBeVal")
class VarCouldBeVal(config: Config) :
    Rule(
        config,
        "Var declaration could be val.",
    ) {

    @Configuration("Whether to ignore uninitialized lateinit vars")
    private val ignoreLateinitVar: Boolean by config(defaultValue = false)

    override fun visit(root: FirFile) {
        val assignmentVisitor = AssignmentVisitor(ignoreLateinitVar)
        root.accept(assignmentVisitor)

        assignmentVisitor.getNonReAssignedDeclarations().forEach { property ->
            report(
                Finding(
                    Entity.from(property, fileContext),
                    "Variable '${property.name.asString()}' could be val.",
                ),
            )
        }
    }

    private class AssignmentVisitor(private val ignoreLateinitVar: Boolean) : FirVisitorVoid() {

        private val enclosingClasses = ArrayDeque<FirClass>()
        private val declarationCandidates = linkedSetOf<FirProperty>()
        private val assignedSymbols = hashSetOf<FirPropertySymbol>()
        private val unresolvedAssignedNames = hashSetOf<String>()
        private val escapeCandidates = mutableMapOf<FirCallableSymbol<*>, MutableList<FirPropertySymbol>>()
        private val escapedProperties = hashSetOf<FirPropertySymbol>()

        fun getNonReAssignedDeclarations(): List<FirProperty> =
            declarationCandidates.filterNot { property ->
                property.symbol in assignedSymbols ||
                    property.symbol in escapedProperties ||
                    property.name.asString() in unresolvedAssignedNames
            }

        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitRegularClass(regularClass: FirRegularClass) {
            enclosingClasses.addLast(regularClass)
            regularClass.acceptChildren(this)
            val _ = enclosingClasses.removeLast()
        }

        override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
            enclosingClasses.addLast(anonymousObject)
            anonymousObject.acceptChildren(this)
            val _ = enclosingClasses.removeLast()
        }

        override fun visitProperty(property: FirProperty) {
            if (property.isDeclarationCandidate()) {
                val _ = declarationCandidates.add(property)
            }
            property.initializer?.let { evaluateAssignmentExpression(property.symbol, it) }
            property.acceptChildren(this)
        }

        override fun visitVariableAssignment(variableAssignment: FirVariableAssignment) {
            recordAssignment(variableAssignment.lValue, variableAssignment.rValue)
            variableAssignment.acceptChildren(this)
        }

        override fun visitAugmentedAssignment(augmentedAssignment: FirAugmentedAssignment) {
            recordAssignment(augmentedAssignment.leftArgument, rValue = null)
            augmentedAssignment.acceptChildren(this)
        }

        override fun visitIncrementDecrementExpression(incrementDecrementExpression: FirIncrementDecrementExpression) {
            recordAssignment(incrementDecrementExpression.expression, rValue = null)
            incrementDecrementExpression.acceptChildren(this)
        }

        private fun recordAssignment(target: FirExpression, rValue: FirExpression?) {
            val lValue = target.unwrapAssignedExpression()
            when (val ref = lValue?.calleeReference) {
                is FirResolvedNamedReference -> {
                    val symbol = (ref.resolvedSymbol as? FirPropertySymbol)?.unwrapFakeOverrides()
                    if (symbol != null) {
                        val _ = assignedSymbols.add(symbol)
                        if (rValue != null) {
                            evaluateAssignmentExpression(symbol, rValue)
                        }
                    }
                }

                is FirErrorNamedReference -> {
                    val _ = unresolvedAssignedNames.add(ref.name.asString())
                }

                else -> Unit
            }
        }

        private fun FirExpression.unwrapAssignedExpression(): FirQualifiedAccessExpression? =
            when (this) {
                is FirQualifiedAccessExpression -> this
                is FirDesugaredAssignmentValueReferenceExpression -> expressionRef.value.unwrapAssignedExpression()
                else -> null
            }

        override fun visitReturnExpression(returnExpression: FirReturnExpression) {
            evaluateReturnExpression(returnExpression.result)
            returnExpression.acceptChildren(this)
        }

        private fun evaluateAssignmentExpression(symbol: FirCallableSymbol<*>, rightExpression: FirExpression) {
            when (rightExpression) {
                is FirAnonymousObjectExpression -> {
                    val escapable = collectEscapableProperties(rightExpression.anonymousObject)
                    val _ = escapeCandidates.getOrPut(symbol) { mutableListOf() }.addAll(escapable)
                }

                is FirWhenExpression -> {
                    for (branch in rightExpression.branches) {
                        evaluateAssignmentExpression(symbol, branch.result)
                    }
                }

                is FirBlock -> {
                    val last = rightExpression.statements.lastOrNull() as? FirExpression ?: return
                    if (last !== rightExpression) {
                        evaluateAssignmentExpression(symbol, last)
                    }
                }
            }
        }

        private fun evaluateReturnExpression(returnedExpression: FirExpression) {
            when (returnedExpression) {
                is FirAnonymousObjectExpression -> {
                    val _ = escapedProperties.addAll(collectEscapableProperties(returnedExpression.anonymousObject))
                }

                is FirPropertyAccessExpression -> {
                    val symbol = returnedExpression.resolvedCallableSymbol()?.unwrapFakeOverrides() ?: return
                    escapeCandidates[symbol]?.let { val _ = escapedProperties.addAll(it) }
                }

                is FirWhenExpression -> {
                    for (branch in returnedExpression.branches) {
                        evaluateReturnExpression(branch.result)
                    }
                }

                is FirBlock -> {
                    val last = returnedExpression.statements.lastOrNull() as? FirExpression ?: return
                    if (last !== returnedExpression) {
                        evaluateReturnExpression(last)
                    }
                }
            }
        }

        // inspects declared properties directly on the anonymous object AST
        @OptIn(DirectDeclarationsAccess::class)
        private fun collectEscapableProperties(anonymousObject: FirAnonymousObject): List<FirPropertySymbol> =
            anonymousObject.declarations
                .filterIsInstance<FirProperty>()
                .filter { !it.isPrivate }
                .map { it.symbol }

        private fun FirProperty.isDeclarationCandidate(): Boolean {
            val source = source ?: return false
            if (source.kind != KtRealSourceElementKind || source.elementType != KtNodeTypes.PROPERTY) return false
            if (name.isSpecial) return false
            if (!isVar || isOverride || (ignoreLateinitVar && isLateInit)) return false
            if (isLocal || isPrivate) return true
            return enclosingClasses.lastOrNull() is FirAnonymousObject
        }
    }
}
