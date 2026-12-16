package dev.defekt.rules.exceptions

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isSubtypeOf
import dev.defekt.fir.utils.isThrowable
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName

/**
 * This rule reports all `objects` including `companion objects` that extend any type of
 * `Throwable`. Throwable instances are not intended for reuse as they are stateful and contain
 * mutable information about a specific exception or error. Hence, global singleton `Throwables`
 * should be avoided.
 *
 * See https://kotlinlang.org/docs/object-declarations.html#object-declarations-overview
 * See https://kotlinlang.org/docs/object-declarations.html#companion-objects
 *
 * <noncompliant>
 * object InvalidCredentialsException : Throwable()
 *
 * object BanException : Exception()
 *
 * object AuthException : RuntimeException()
 * </noncompliant>
 *
 * <compliant>
 * class InvalidCredentialsException : Throwable()
 *
 * class BanException : Exception()
 *
 * class AuthException : RuntimeException()
 * </compliant>
 */
@ActiveByDefault(since = "2.0.0")
class ObjectExtendsThrowable(config: Config) :
    Rule(
        config,
        "An `object` should not extend any type of Throwable. Throwables are stateful and should be instantiated " +
            "only when needed for when a specific error occurs. An `object`, being a singleton, that extends any " +
            "type of Throwable consequently introduces a global singleton exception whose instance may be " +
            "inadvertently reused from multiple places, thus introducing shared mutable state.",
    ) {

    override fun visitRegularClass(regularClass: FirRegularClass) {
        visitElement(regularClass)
        if (regularClass.isObject && regularClass.isSubtypeOfThrowable()) {
            report(
                regularClass,
                "${regularClass.name.asString()} should be a class instead of an " +
                    "object because it is a subtype of Throwable.",
            )
        }
    }

    private fun FirRegularClass.isSubtypeOfThrowable(): Boolean =
        superTypeRefs.any { ref ->
            val type = ref.coneTypeOrNull ?: return@any false
            type.isThrowable(session) || type.isSubtypeOf(JAVA_THROWABLE_CLASS_ID, session)
        }

    companion object {
        private val JAVA_THROWABLE_CLASS_ID = ClassId.topLevel(FqName("java.lang.Throwable"))
    }
}
