package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.api.valuesWithReason
import dev.defekt.fir.utils.pathGlobToRegex
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirImport

/**
 * Reports all imports that are forbidden.
 *
 * This rule allows to set a list of forbidden [forbiddenImports].
 * This can be used to discourage the use of unstable, experimental or deprecated APIs.
 * Imports are configured as glob patterns and may be exact imports such as `kotlin.jvm.JvmField`
 * or wildcard imports such as `java.util.*`. Each entry can also include a reason that is shown in the finding.
 * Use [allowedImports] to declare exceptions to broader forbidden globs:
 *
 * ```yaml
 * ForbiddenImport:
 *   active: true
 *   forbiddenImports:
 *     - value: 'kotlin.jvm.JvmField'
 *       reason: 'Use explicit backing properties instead.'
 *     - value: 'java.util.*'
 *       reason: 'Use Kotlin standard library APIs instead.'
 *   allowedImports:
 *     - 'java.util.UUID'
 * ```
 *
 * Patterns are matched against the fully qualified name of the import and follow detekt's
 * [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns).
 *
 * An import is reported only if it matches [forbiddenImports] and no entry of
 * [allowedImports], so `allowedImports` always wins. Aliased imports are matched by their
 * original name, which means `import java.util.List as JList` is reported by the pattern
 * `java.util.List`.
 *
 * <noncompliant>
 * import kotlin.jvm.JvmField
 * import java.util.Date
 * </noncompliant>
 *
 * <compliant>
 * import java.util.UUID
 * </compliant>
 */
class ForbiddenImport(config: Config) :
    Rule(
        config,
        "Mark forbidden imports. A forbidden import could be an import for an unstable / experimental api " +
            "and hence you might want to mark it as forbidden in order to get warned about the usage.",
    ) {

    @Configuration(
        "List of imports, specified as glob patterns, that are forbidden. " +
            "A pattern has to match the whole fully qualified name, where `*` matches zero or more " +
            "characters including `.` and `?` matches exactly one character. " +
            "Entries may either be plain strings or value/reason pairs, allowing you to specify the reason why each " +
            "individual import is forbidden.",
    )
    private val forbiddenImports: List<Forbidden> by config(valuesWithReason()) { list ->
        list.map { Forbidden(it.value.pathGlobToRegex(), it.reason) }
    }

    @Configuration(
        "List of imports, specified as glob patterns, to explicitly allow. " +
            "Use this to specify exceptions to broader forbidden imports. " +
            "An import that matches both lists is not reported.",
    )
    private val allowedImports: List<Regex> by config(emptyList<String>()) { list ->
        list.map { it.pathGlobToRegex() }
    }

    override fun visitFile(file: FirFile) {
        super.visitFile(file)
        file.imports.forEach(::checkImport)
    }

    private fun checkImport(import: FirImport) {
        val fqName = import.importedFqName?.asString() ?: return
        val importPath = if (import.isAllUnder) "$fqName.*" else fqName
        val forbidden = forbiddenImports.find { it.import.matches(importPath) } ?: return

        if (importIsExplicitlyAllowed(importPath)) {
            return
        }
        val reason = forbidden.reason?.let { "The import `$importPath` has been forbidden: $it" }
            ?: defaultReason(importPath)

        report(Finding(Entity.from(import, fileContext), reason))
    }

    private fun defaultReason(forbiddenImport: String): String =
        "The import `$forbiddenImport` has been forbidden in the detekt config."

    private fun importIsExplicitlyAllowed(import: String): Boolean = allowedImports.any { it.matches(import) }
}

private data class Forbidden(val import: Regex, val reason: String?)
