package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isAllowedExceptionName
import dev.defekt.fir.utils.resolvedCallableSymbol
import dev.defekt.fir.utils.sourceTextOf
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.expressions.FirCatch
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Exceptions should not be swallowed. This rule reports all instances where exceptions are `caught` and not correctly
 * passed (e.g. as a cause) into a newly thrown exception.
 *
 * The exception types configured in `ignoredExceptionTypes` indicate nonexceptional outcomes.
 * These by default configured exception types are part of Java.
 * Therefore, Kotlin developers have to handle them by using the catch clause.
 * For that reason, this rule ignores that these configured exception types are caught.
 *
 * <noncompliant>
 * fun foo() {
 *     try {
 *         // ...
 *     } catch(e: IOException) {
 *         throw MyException(e.message) // e is swallowed
 *     }
 *     try {
 *         // ...
 *     } catch(e: IOException) {
 *         throw MyException() // e is swallowed
 *     }
 *     try {
 *         // ...
 *     } catch(e: IOException) {
 *         bar() // exception is unused
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     try {
 *         // ...
 *     } catch(e: IOException) {
 *         throw MyException(e)
 *     }
 *     try {
 *         // ...
 *     } catch(e: IOException) {
 *         println(e) // logging is ok here
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class SwallowedException(config: Config) :
    Rule(config, "The caught exception is swallowed. The original exception could be lost.") {

    @Configuration("exception types which should be ignored (both in the catch clause and body)")
    private val ignoredExceptionTypes: List<String> by config(EXCEPTIONS_IGNORED_BY_DEFAULT) { exceptions ->
        exceptions.map { it.removePrefix("*").removeSuffix("*") }
    }

    @Configuration("ignores too generic exception types which match this regex")
    private val allowedExceptionNameRegex: Regex by config("_|(ignore|expected).*", String::toRegex)

    override fun visitCatch(catch: FirCatch) {
        val catchParameter = catch.parameter
        val exceptionTypeText = lightTree?.sourceTextOf(catchParameter.returnTypeRef)
            ?: catchParameter.returnTypeRef.coneTypeOrNull?.classId?.shortClassName?.asString()
        if (!ignoredExceptionTypes.any { exceptionTypeText?.contains(it, ignoreCase = true) == true } &&
            isExceptionSwallowedOrUnused(catch) &&
            !catch.isAllowedExceptionName(allowedExceptionNameRegex)
        ) {
            report(catchParameter, description)
        }
        visitElement(catch)
    }

    private fun isExceptionSwallowedOrUnused(catch: FirCatch): Boolean =
        isExceptionUnused(catch) || isExceptionSwallowed(catch)

    private fun isExceptionUnused(catch: FirCatch): Boolean {
        val paramSymbol = catch.parameter.symbol
        var used = false
        catch.block.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!used) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                    if (propertyAccessExpression.resolvedCallableSymbol() == paramSymbol ||
                        propertyAccessExpression.calleeReference.name.asString() in ignoredExceptionTypes
                    ) {
                        used = true
                    }
                    visitElement(propertyAccessExpression)
                }

                override fun visitFunctionCall(functionCall: FirFunctionCall) {
                    val calleeName = functionCall.calleeReference.name.asString()
                    val resolvedClassName = functionCall.resolvedType.classId?.shortClassName?.asString()
                    if (calleeName in ignoredExceptionTypes || resolvedClassName in ignoredExceptionTypes) {
                        used = true
                    }
                    visitElement(functionCall)
                }
            },
        )
        return !used
    }

    private fun isExceptionSwallowed(catch: FirCatch): Boolean {
        val paramSymbol = catch.parameter.symbol
        val localInitializers = mutableMapOf<FirPropertySymbol, FirExpression>()
        var swallowed = false

        catch.block.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!swallowed) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitProperty(property: FirProperty) {
                    property.initializer?.let { localInitializers[property.symbol] = it }
                    visitElement(property)
                }

                override fun visitThrowExpression(throwExpression: FirThrowExpression) {
                    if (isThrowSwallowingException(throwExpression, paramSymbol, localInitializers)) {
                        swallowed = true
                    }
                    visitElement(throwExpression)
                }
            },
        )
        return swallowed
    }

    private fun isThrowSwallowingException(
        throwExpression: FirThrowExpression,
        paramSymbol: FirPropertySymbol,
        localInitializers: Map<FirPropertySymbol, FirExpression>,
    ): Boolean {
        // true means the reference only accessed a member on the exception (swallowed), false means direct use
        val referenceKinds = mutableListOf<Boolean>()
        val parentStack = ArrayDeque<FirElement>()

        throwExpression.exception.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    parentStack.addLast(element)
                    element.acceptChildren(this)
                    val _ = parentStack.removeLast()
                }

                override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
                    val symbol = propertyAccessExpression.resolvedCallableSymbol()
                    if (symbol == paramSymbol) {
                        val qualifiedParent = enclosingQualifiedReceiverParent(propertyAccessExpression, parentStack)
                        val isSwallowedAccess = qualifiedParent != null && qualifiedParent !== throwExpression.exception
                        val _ = referenceKinds.add(isSwallowedAccess)
                    } else if (symbol is FirPropertySymbol && symbol in localInitializers) {
                        classifyInitializer(localInitializers[symbol], paramSymbol)?.let { isSwallowed ->
                            val _ = referenceKinds.add(isSwallowed)
                        }
                    }
                    visitElement(propertyAccessExpression)
                }
            },
        )

        return referenceKinds.isNotEmpty() && referenceKinds.all { it }
    }

    private fun enclosingQualifiedReceiverParent(
        expression: FirExpression,
        parentStack: ArrayDeque<FirElement>,
    ): FirQualifiedAccessExpression? {
        var current: FirElement = expression
        for (index in parentStack.indices.reversed()) {
            val parent = parentStack[index]
            if (parent is FirSmartCastExpression) {
                current = parent
                continue
            }
            if (parent is FirQualifiedAccessExpression && parent.explicitReceiver === current) {
                return parent
            }
            return null
        }
        return null
    }

    private fun classifyInitializer(initializer: FirExpression?, paramSymbol: FirPropertySymbol): Boolean? {
        val unwrapped = initializer?.unwrapSmartCast() ?: return null
        if (unwrapped is FirPropertyAccessExpression && unwrapped.resolvedCallableSymbol() == paramSymbol) {
            return false
        }
        if (unwrapped is FirQualifiedAccessExpression) {
            val receiver = unwrapped.explicitReceiver?.unwrapSmartCast()
            if (receiver is FirPropertyAccessExpression && receiver.resolvedCallableSymbol() == paramSymbol) {
                return true
            }
        }
        return null
    }

    private fun FirExpression.unwrapSmartCast(): FirExpression =
        if (this is FirSmartCastExpression) originalExpression else this

    companion object {
        @JvmStatic
        val EXCEPTIONS_IGNORED_BY_DEFAULT = listOf(
            "InterruptedException",
            "MalformedURLException",
            "NumberFormatException",
            "ParseException",
        )
    }
}
