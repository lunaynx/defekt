package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isOverride
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirAnonymousObjectExpression
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.resolve.FirSamResolver
import org.jetbrains.kotlin.fir.symbols.impl.FirAnonymousObjectSymbol
import org.jetbrains.kotlin.fir.types.coneType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * An anonymous object that does nothing other than the implementation of a single method
 * can be used as a lambda.
 *
 * See [SAM conversions](https://kotlinlang.org/docs/java-interop.html#sam-conversions),
 * [Functional (SAM) interfaces](https://kotlinlang.org/docs/fun-interfaces.html)
 *
 * <noncompliant>
 * object : Foo {
 *     override fun bar() {
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * Foo {
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class ObjectLiteralToLambda(config: Config) :
    Rule(
        config,
        "Report object literals that can be changed to lambdas.",
    ) {

    override fun visitAnonymousObjectExpression(anonymousObjectExpression: FirAnonymousObjectExpression) {
        visitElement(anonymousObjectExpression)

        val anonymousObject = anonymousObjectExpression.anonymousObject
        val superType = anonymousObject.superTypeRefs.singleOrNull()?.coneType ?: return
        val samResolver = FirSamResolver(session, fileContext.checkerContext.sessionHolder.scopeSession)
        if (samResolver.isSamType(superType) && anonymousObject.hasConvertibleMethod()) {
            report(anonymousObjectExpression, description)
        }
    }

    // direct declarations of the anonymous object are inspected read-only to verify single SAM override
    @OptIn(DirectDeclarationsAccess::class)
    private fun FirAnonymousObject.hasConvertibleMethod(): Boolean {
        val singleNamedMethod = declarations
            .filterNot { it is FirConstructor }
            .singleOrNull() as? FirNamedFunction
        val functionBody = singleNamedMethod?.body ?: return false
        return singleNamedMethod.isOverride && !functionBody.referencesObject(symbol)
    }

    private fun FirElement.referencesObject(objectSymbol: FirAnonymousObjectSymbol): Boolean {
        var found = false
        accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (found) return
                    element.acceptChildren(this)
                }

                override fun visitThisReceiverExpression(thisReceiverExpression: FirThisReceiverExpression) {
                    if (thisReceiverExpression.calleeReference.boundSymbol == objectSymbol) {
                        found = true
                        return
                    }
                    visitElement(thisReceiverExpression)
                }
            }
        )
        return found
    }
}
