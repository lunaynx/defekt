package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.pathGlobToRegex
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.resolve.lookupSuperTypes

/**
 * Reports classes that extend a forbidden parent class.
 *
 * This rule allows to forbid the inheritance from specific classes, for example when a project defines a custom
 * replacement which is different from what the community recommends. Unlike `ForbiddenImport`, this rule uses type
 * resolution, so it also reports subclasses that do not mention the forbidden parent at all - neither in an import
 * nor in the class declaration - because the parent is inherited transitively through an intermediate class.
 *
 * Superclasses are configured as glob patterns and may be exact names such as `androidx.lifecycle.ViewModel`
 * or wildcard patterns such as `com.example.internal.*`. Each entry can also include a reason that is shown in
 * the finding. Patterns are matched against the fully qualified name of the parent and follow detekt's
 * [simple glob syntax](https://detekt.dev/docs/introduction/glob-patterns#simple-patterns).
 *
 * Implementing a forbidden interface is reported as well, because from the type system's perspective an interface
 * is a supertype too.
 *
 * ```yaml
 * ForbiddenSuperclass:
 *   active: false
 *   parentClasses:
 *     - value: 'androidx.lifecycle.ViewModel'
 *       reason: 'Use the custom BaseViewModel of this project instead.'
 *     - value: 'java.lang.Thread'
 *       reason: 'Use coroutines or java.util.concurrent instead.'
 * ```
 *
 * <noncompliant>
 * class CustomViewModel : androidx.lifecycle.ViewModel()
 *
 * open class BaseViewModel : ViewModel()
 * class AnotherViewModel : BaseViewModel()
 * </noncompliant>
 *
 * <compliant>
 * class CustomViewModel : BaseViewModel()
 * </compliant>
 */
class ForbiddenSuperclass(config: Config) :
    Rule(
        config,
        "Mark forbidden parent classes. Extending a forbidden class could indicate a violation of an " +
            "architecture decision of your project.",
    ) {

    @Configuration(
        "List of parent classes, specified as glob patterns, that are forbidden. " +
            "A pattern has to match the whole fully qualified name, where `*` matches zero or more " +
            "characters including `.` and `?` matches exactly one character. " +
            "Entries may either be plain strings or value/reason pairs, allowing you to specify the reason why each " +
            "individual parent class is forbidden.",
    )
    private val parentClasses: List<ForbiddenParent> by config(valuesWithReason()) { list ->
        list.map { ForbiddenParent(it.value, it.value.pathGlobToRegex(), it.reason) }
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)
        if (parentClasses.isEmpty() || regularClass.isInterface) return

        val transitiveSuperTypes = lookupSuperTypes(
            klass = regularClass,
            lookupInterfaces = true,
            deep = true,
            useSiteSession = session,
            substituteTypes = false,
        )

        val forbiddenParent = transitiveSuperTypes.firstNotNullOfOrNull { superType ->
            val fqName = superType.classId?.asFqNameString() ?: return@firstNotNullOfOrNull null
            parentClasses.firstOrNull { it.matches(fqName) }
        }
        if (forbiddenParent != null) {
            val reason = forbiddenParent.reason?.let {
                "The parent class `${forbiddenParent.original}` has been forbidden: $it"
            } ?: defaultReason(forbiddenParent.original)

            report(Finding(Entity.atName(regularClass, fileContext), reason))
        }
    }

    private fun defaultReason(forbiddenParent: String): String =
        "The parent class `$forbiddenParent` has been forbidden in the detekt config."

    private data class ForbiddenParent(val original: String, val value: Regex, val reason: String?) {

        fun matches(fqName: String): Boolean = value.matches(fqName)
    }
}
