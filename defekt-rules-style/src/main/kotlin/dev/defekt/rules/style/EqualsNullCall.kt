package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.isNullLiteral
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall

/**
 * To compare an object with `null` prefer using `==`. This rule detects and reports instances in the code where the
 * `equals()` method is used to compare a value with `null`.
 *
 * <noncompliant>
 * fun isNull(str: String) = str.equals(null)
 * </noncompliant>
 *
 * <compliant>
 * fun isNull(str: String) = str == null
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class EqualsNullCall(config: Config) :
    Rule(config, "Equals() method is called with null as parameter. Consider using == to compare to null.") {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        val isRealCall = functionCall.source?.kind is KtRealSourceElementKind
        if (isRealCall && functionCall.calleeReference.name.asString() == "equals" && hasNullParameter(functionCall)) {
            report(Finding(Entity.from(functionCall, fileContext), description))
        } else {
            super.visitFunctionCall(functionCall)
        }
    }

    private fun hasNullParameter(functionCall: FirFunctionCall): Boolean =
        functionCall.argumentListExpressions().singleOrNull()?.isNullLiteral == true
}
