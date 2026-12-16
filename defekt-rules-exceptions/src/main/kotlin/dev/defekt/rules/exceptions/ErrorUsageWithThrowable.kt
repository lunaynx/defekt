package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.isThrowable
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * This rule reports usage of `error` method with [Throwable] parameter, i.e, `error(throwable)`.
 * The above will result in `throw IllegalStateException(throwable.toString())` which doesn't
 * provide any info about `throwable.message` or `stackTrace`.
 * Instead, use `throw IllegalStateException(throwable)` to rethrow the throwable as `IllegalStateException`.
 *
 * <noncompliant>
 * fun foo() {
 *     try {
 *         // ... some code
 *     } catch(e: IOException) {
 *         // some addition handling
 *         error(e)
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * fun foo() {
 *     try {
 *         // ... some code
 *     } catch(e: IOException) {
 *         // some addition handling
 *         throw e // or throw IllegalStateException(<some custom error msg>, e)
 *     }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class ErrorUsageWithThrowable(config: Config) :
    Rule(
        config,
        "Passing `Throwable` in `error` method is ambiguous. Use " +
            "`error(throwable.message ?: \"No error message provided\")` instead.",
    ) {

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        visitElement(functionCall)
        if (functionCall.calleeSymbol()?.callableId != ERROR_CALLABLE_ID) return
        val errorMsgValueArg = functionCall.argumentListExpressions().firstOrNull() ?: return
        val argType = errorMsgValueArg.resolvedType
        if (argType.classId == JAVA_THROWABLE_CLASS_ID ||
            argType.isThrowable(session) ||
            argType.isSubtypeOf(JAVA_THROWABLE_CLASS_ID, session)
        ) {
            report(errorMsgValueArg, description)
        }
    }

    companion object {
        private val ERROR_CALLABLE_ID = CallableId(StandardClassIds.BASE_KOTLIN_PACKAGE, Name.identifier("error"))
        private val JAVA_THROWABLE_CLASS_ID = ClassId.topLevel(FqName("java.lang.Throwable"))
    }
}
