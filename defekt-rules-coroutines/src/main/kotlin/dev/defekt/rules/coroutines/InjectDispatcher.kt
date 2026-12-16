package dev.defekt.rules.coroutines

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirValueParameter
import org.jetbrains.kotlin.fir.declarations.utils.fromPrimaryConstructor
import org.jetbrains.kotlin.fir.expressions.FirDelegatedConstructorCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName

/**
 * Always use dependency injection to inject dispatchers for easier testing.
 * This rule is based on the recommendation
 * https://developer.android.com/kotlin/coroutines/coroutines-best-practices#inject-dispatchers
 *
 * <noncompliant>
 * fun myFunc() {
 *     coroutineScope(Dispatchers.IO)
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun myFunc(dispatcher: CoroutineDispatcher = Dispatchers.IO) {
 *     coroutineScope(dispatcher)
 * }
 *
 * class MyRepository(dispatchers: CoroutineDispatcher = Dispatchers.IO)
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class InjectDispatcher(config: Config) :
    Rule(
        config,
        "Don't hardcode dispatchers when creating new coroutines or calling `withContext`. " +
            "Use dependency injection for dispatchers to make testing easier.",
    ) {

    @Configuration("The names of dispatchers to detect by this rule")
    private val dispatcherNames: Set<String> by config(listOf("IO", "Default", "Unconfined")) { it.toSet() }

    private val parentStack = ArrayDeque<FirElement>()

    override fun preVisit(root: FirFile) {
        parentStack.clear()
    }

    override fun visitElement(element: FirElement) {
        parentStack.addLast(element)
        element.acceptChildren(this)
        val _ = parentStack.removeLast()
    }

    override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
        visitElement(propertyAccessExpression)
        val referencedName = propertyAccessExpression.calleeReference.name.asString()
        if (referencedName !in dispatcherNames) return
        if (!propertyAccessExpression.resolvedType.isSubtypeOf(COROUTINE_DISPATCHER, session)) return

        val isUsedAsParameter = parentStack.any { it is FirValueParameter || it is FirDelegatedConstructorCall }
        if (!isUsedAsParameter && !propertyAccessExpression.isReceiverInjected()) {
            report(
                propertyAccessExpression,
                "Dispatcher $referencedName is used without dependency injection.",
            )
        }
    }

    private fun FirPropertyAccessExpression.isReceiverInjected(): Boolean {
        val receiver = when (val explicit = explicitReceiver) {
            is FirSmartCastExpression -> explicit.originalExpression
            else -> explicit
        } as? FirPropertyAccessExpression ?: return false
        val receiverSymbol = receiver.resolvedCallableSymbol() ?: return false
        return when (receiverSymbol) {
            is FirValueParameterSymbol -> true
            is FirPropertySymbol -> {
                // read-only check whether the receiver property originates from a primary constructor parameter
                @OptIn(SymbolInternals::class)
                receiverSymbol.fir.fromPrimaryConstructor == true
            }
            else -> false
        }
    }

    companion object {
        private val COROUTINE_DISPATCHER = ClassId.topLevel(FqName("kotlinx.coroutines.CoroutineDispatcher"))
    }
}
