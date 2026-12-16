package dev.defekt.rules.potentialbugs

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isMarkedNullable
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.argument
import org.jetbrains.kotlin.fir.types.resolvedType

/**
 * Reports unsafe calls on nullable types. These calls will throw a NullPointerException in case
 * the nullable value is null. Kotlin provides many ways to work with nullable types to increase
 * null safety. Guard the code appropriately to prevent NullPointerExceptions.
 *
 * <noncompliant>
 * fun foo(str: String?) {
 *     println(str!!.length)
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo(str: String?) {
 *     println(str?.length)
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class UnsafeCallOnNullableType(config: Config) :
    Rule(
        config,
        "Unsafe calls on nullable types detected. These calls will throw a NullPointerException in case " +
            "the nullable value is null.",
    ) {

    override fun visitCheckNotNullCall(checkNotNullCall: FirCheckNotNullCall) {
        super.visitCheckNotNullCall(checkNotNullCall)

        if (checkNotNullCall.source?.kind != KtRealSourceElementKind) return
        if (checkNotNullCall.argument.resolvedType.isMarkedNullable) {
            report(
                checkNotNullCall,
                "Calling !! on a nullable type will throw a " +
                    "NullPointerException at runtime in case the value is null. It should be avoided.",
            )
        }
    }
}
