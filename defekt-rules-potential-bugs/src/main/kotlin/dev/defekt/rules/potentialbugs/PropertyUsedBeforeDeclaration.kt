package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousInitializer
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirClassLikeDeclaration
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Reports properties that are used before declaration, including properties accessed through private
 * functions during construction.
 *
 * <noncompliant>
 * class C {
 *     private val number
 *         get() = if (isValid) 1 else 0
 *
 *     val list = listOf(number)
 *
 *     private val isValid = true
 * }
 *
 * fun main() {
 *     println(C().list) // [0]
 * }
 * </noncompliant>
 *
 * <compliant>
 * class C {
 *     private val isValid = true
 *
 *     private val number
 *         get() = if (isValid) 1 else 0
 *
 *     val list = listOf(number)
 * }
 *
 * fun main() {
 *     println(C().list) // [1]
 * }
 * </compliant>
 */
class PropertyUsedBeforeDeclaration(config: Config) :
    Rule(
        config,
        "Properties before declaration should not be used.",
    ) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        checkClass(regularClass)
        super.visitRegularClass(regularClass)
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        checkClass(anonymousObject)
        super.visitAnonymousObject(anonymousObject)
    }

    private fun checkClass(klass: FirClass) {
        // direct source declarations are inspected in declaration order within this class body
        @OptIn(DirectDeclarationsAccess::class)
        val bodyMembers = klass.declarations
            .filter { declaration ->
                declaration !is FirClassLikeDeclaration &&
                    declaration !is FirConstructor &&
                    !(declaration is FirProperty && declaration.source?.elementType == KtNodeTypes.VALUE_PARAMETER) &&
                    declaration.source?.kind == KtRealSourceElementKind
            }
            .sortedBy { it.source?.startOffset ?: Int.MAX_VALUE }

        val allProperties = bodyMembers.filterIsInstance<FirProperty>().map { it.symbol }.toSet()
        if (allProperties.isEmpty()) return

        val privateFunctions = bodyMembers
            .filterIsInstance<FirNamedFunction>()
            .filter { it.isPrivate }
            .associateBy { it.symbol }

        val declaredProperties = mutableSetOf<FirPropertySymbol>()
        val reportedReferences: MutableSet<FirPropertyAccessExpression> =
            Collections.newSetFromMap(IdentityHashMap())

        fun reportIfUsedBeforeDeclaration(reference: FirPropertyAccessExpression) {
            if (reference.source?.kind != KtRealSourceElementKind) return
            val propSymbol = reference.resolvedCallableSymbol() as? FirPropertySymbol ?: return
            if (propSymbol !in allProperties || propSymbol in declaredProperties) return
            if (reportedReferences.add(reference)) {
                report(reference, "'${propSymbol.name.asString()}' is used before declaration.")
            }
        }

        fun reportCallsAccessingUndeclaredProperties(root: FirElement) {
            val visitedFunctions = mutableSetOf<FirNamedFunctionSymbol>()

            fun visitFunction(function: FirNamedFunction) {
                if (!visitedFunctions.add(function.symbol)) return
                function.forEachDescendantIgnoringNestedDeclarations(
                    onReference = ::reportIfUsedBeforeDeclaration,
                    onCall = { call ->
                        val target = (call.calleeSymbol() as? FirNamedFunctionSymbol)?.let(privateFunctions::get)
                        if (target != null) {
                            visitFunction(target)
                        }
                    },
                )
            }

            root.forEachDescendantIgnoringNestedDeclarations(
                onReference = {},
                onCall = { call ->
                    val target = (call.calleeSymbol() as? FirNamedFunctionSymbol)?.let(privateFunctions::get)
                    if (target != null) {
                        visitFunction(target)
                    }
                },
            )
        }

        for (member in bodyMembers) {
            member.accept(
                object : FirVisitorVoid() {
                    override fun visitElement(element: FirElement) {
                        element.acceptChildren(this)
                    }

                    override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                        reportIfUsedBeforeDeclaration(propertyAccessExpression)
                        super.visitPropertyAccessExpression(propertyAccessExpression)
                    }
                },
            )

            member.constructionInitializer()?.let(::reportCallsAccessingUndeclaredProperties)

            if (member is FirProperty) {
                val _ = declaredProperties.add(member.symbol)
            }
        }
    }

    private fun FirDeclaration.constructionInitializer(): FirElement? =
        when (this) {
            is FirAnonymousInitializer -> body
            is FirProperty -> initializer
            else -> null
        }

    private fun FirElement.forEachDescendantIgnoringNestedDeclarations(
        onReference: (FirPropertyAccessExpression) -> Unit,
        onCall: (FirFunctionCall) -> Unit,
    ) {
        val root = this
        accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitNamedFunction(namedFunction: FirNamedFunction) {
                    if (namedFunction === root) {
                        super.visitNamedFunction(namedFunction)
                    }
                }

                override fun visitRegularClass(regularClass: FirRegularClass) {
                    if (regularClass === root) {
                        super.visitRegularClass(regularClass)
                    }
                }

                override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
                    if (anonymousObject === root) {
                        super.visitAnonymousObject(anonymousObject)
                    }
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    onCall(functionCall)
                    super.visitFunctionCall(functionCall)
                }

                override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                    onReference(propertyAccessExpression)
                    super.visitPropertyAccessExpression(propertyAccessExpression)
                }
            },
        )
    }
}
