package dev.defekt.rules.potentialbugs

import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.KtFakeSourceElementKind
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.getDeprecation
import org.jetbrains.kotlin.fir.expressions.FirDelegatedConstructorCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirResolvedQualifier
import org.jetbrains.kotlin.fir.references.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.resolve.toSymbol
import org.jetbrains.kotlin.fir.symbols.FirBasedSymbol
import org.jetbrains.kotlin.fir.types.ConeClassLikeType
import org.jetbrains.kotlin.fir.types.FirResolvedTypeRef
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Deprecated elements are expected to be removed in the future. Alternatives should be found if possible.
 */
@Alias("DEPRECATION")
class Deprecation(config: Config) :
    Rule(
        config,
        "Deprecated elements should not be used.",
    ) {

    private val reportedLocations: MutableSet<Triple<Int, Int, String>> = mutableSetOf()

    override fun preVisit(root: FirFile) {
        reportedLocations.clear()
    }

    override fun visitProperty(property: FirProperty) {
        val delegate = property.delegate
        val delegateSource = delegate?.source
        if (delegate != null && delegateSource != null) {
            checkDelegatedAccessorCalls(property.getter?.body, delegateSource)
            checkDelegatedAccessorCalls(property.setter?.body, delegateSource)
            if (delegate is FirFunctionCall && delegate.source?.kind !is KtRealSourceElementKind) {
                delegate.calleeReference.toResolvedCallableSymbol()?.let { symbol ->
                    reportIfDeprecated(symbol, delegate, delegateSource)
                }
            }
        }
        super.visitProperty(property)
    }

    private fun checkDelegatedAccessorCalls(body: FirElement?, delegateSource: KtSourceElement) {
        if (body == null) return
        body.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    val symbol = functionCall.calleeReference.toResolvedCallableSymbol()
                    if (symbol != null) {
                        reportIfDeprecated(symbol, functionCall, delegateSource)
                    }
                    super.visitFunctionCall(functionCall)
                }
            }
        )
    }

    override fun visitQualifiedAccessExpression(qualifiedAccessExpression: FirQualifiedAccessExpression) {
        val source = qualifiedAccessExpression.source
        val isReal = source?.kind == KtRealSourceElementKind
        val isDelegateAccessor = source?.kind is KtFakeSourceElementKind.DelegatedPropertyAccessor
        if (source != null && (isReal || isDelegateAccessor)) {
            val symbol = qualifiedAccessExpression.calleeReference.toResolvedCallableSymbol()
            if (symbol != null) {
                reportIfDeprecated(symbol, qualifiedAccessExpression, source)
            }
        }
        super.visitQualifiedAccessExpression(qualifiedAccessExpression)
    }

    override fun visitResolvedQualifier(resolvedQualifier: FirResolvedQualifier) {
        val source = resolvedQualifier.source
        if (source != null && source.kind == KtRealSourceElementKind) {
            val symbol = resolvedQualifier.qualifierSymbol ?: resolvedQualifier.accessedObjectSymbol
            if (symbol != null) {
                reportIfDeprecated(symbol, resolvedQualifier, source)
            }
        }
        super.visitResolvedQualifier(resolvedQualifier)
    }

    override fun visitResolvedTypeRef(resolvedTypeRef: FirResolvedTypeRef) {
        val source = resolvedTypeRef.source
        if (source != null && source.kind == KtRealSourceElementKind) {
            val classLikeType = resolvedTypeRef.coneType as? ConeClassLikeType
            val symbol = classLikeType?.lookupTag?.toSymbol(session)
            if (symbol != null) {
                reportIfDeprecated(symbol, resolvedTypeRef, source)
            }
        }
        super.visitResolvedTypeRef(resolvedTypeRef)
    }

    override fun visitDelegatedConstructorCall(delegatedConstructorCall: FirDelegatedConstructorCall) {
        val source = delegatedConstructorCall.constructedTypeRef.source ?: delegatedConstructorCall.source
        if (source != null && source.kind == KtRealSourceElementKind) {
            val constructorSymbol = delegatedConstructorCall.calleeReference.toResolvedCallableSymbol()
            if (constructorSymbol != null) {
                reportIfDeprecated(constructorSymbol, delegatedConstructorCall, source)
            }
        }
        super.visitDelegatedConstructorCall(delegatedConstructorCall)
    }

    private fun reportIfDeprecated(symbol: FirBasedSymbol<*>, element: FirElement, source: KtSourceElement) {
        val deprecationInfo = symbol.getDeprecation(session, element) ?: return
        val message = deprecationInfo.getMessage(session).orEmpty()
        val key = Triple(source.startOffset, source.endOffset, message)
        if (!reportedLocations.add(key)) return

        val text = fileContext.signatureOf(source)
        report(
            Finding(
                Entity.from(source, fileContext),
                """$text is deprecated with message "$message"""",
            )
        )
    }
}
