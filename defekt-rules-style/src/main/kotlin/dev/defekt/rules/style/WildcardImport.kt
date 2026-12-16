package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * Wildcard imports should be replaced with imports using fully qualified class names. This helps increase clarity of
 * which classes are imported and helps prevent naming conflicts.
 *
 * Library updates can introduce naming clashes with your own classes which might result in compilation errors.
 *
 * **NOTE**: This rule has a twin implementation NoWildcardImports in the ktlint rule set.
 * When suppressing an issue of WildcardImport in the baseline file, make sure to suppress the corresponding NoWildcardImports issue.
 *
 * <noncompliant>
 * import dev.defekt.*
 *
 * class DefektElements {
 *     val element1 = DefektElement1()
 *     val element2 = DefektElement2()
 * }
 * </noncompliant>
 *
 * <compliant>
 * import dev.defekt.DefektElement1
 * import dev.defekt.DefektElement2
 *
 * class DefektElements {
 *     val element1 = DefektElement1()
 *     val element2 = DefektElement2()
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class WildcardImport(config: Config) :
    Rule(
        config,
        "Wildcard imports should be replaced with imports using fully qualified class names. " +
            "Wildcard imports can lead to naming conflicts. " +
            "A library update can introduce naming clashes with your classes which " +
            "results in compilation errors.",
    ) {

    @Configuration("Define a list of package names that should be allowed to be imported with wildcard imports.")
    private val excludeImports: List<String> by config(listOf("java.util.*")) { imports ->
        imports.map { it.removePrefix("*").removeSuffix("*") }
    }

    override fun visit(root: FirFile) {
        for (import in root.imports) {
            if (!import.isAllUnder) continue
            val fqName = import.importedFqName?.asString() ?: continue
            val importPath = "$fqName.*"
            if (excludeImports.any { importPath.contains(it, ignoreCase = true) }) {
                continue
            }
            report(
                Finding(
                    Entity.from(import, fileContext),
                    "$importPath is a wildcard import. Replace it with fully qualified imports.",
                ),
            )
        }
    }
}
