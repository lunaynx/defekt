package dev.defekt.rules.performance

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall

/**
 * Avoid temporary objects when converting primitive types to String. This has a performance penalty when compared
 * to using primitive types directly.
 * To solve this issue, remove the wrapping type.
 *
 * <noncompliant>
 * val i = Integer(1).toString() // temporary Integer instantiation just for the conversion
 * </noncompliant>
 *
 * <compliant>
 * val i = Integer.toString(1)
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class UnnecessaryTemporaryInstantiation(config: Config) :
    Rule(
        config,
        "Avoid temporary objects when converting primitive types to `String`.",
    ) {

    private val types: Set<String> = hashSetOf("Boolean", "Byte", "Short", "Integer", "Long", "Float", "Double")

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        super.visitFunctionCall(functionCall)

        if (functionCall.calleeReference.name.asString() != "toString") return
        if (functionCall.argumentListExpressions().isNotEmpty()) return

        val receiver = functionCall.explicitReceiver as? FirFunctionCall ?: return
        if (receiver.calleeReference.name.asString() in types) {
            report(Finding(Entity.from(receiver, fileContext), description))
        }
    }
}
