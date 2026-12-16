package dev.defekt.rules.naming

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.pathGlobToRegex
import dev.defekt.rules.naming.util.rawIdentifierText
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Reports class names which are forbidden per configuration. By default, this rule does not report any classes.
 * This can be used to prevent the use of overly generic class names like `*Manager` or names shadowing common
 * types like `LocalDate`.
 */
class ForbiddenClassName(config: Config) : Rule(config, "Forbidden class name as per configuration detected.") {

    @Configuration(
        "List of simple glob patterns to be disallowed. Each pattern is matched against the class name. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns).",
    )
    private val forbiddenName: List<Regex> by config(emptyList<String>()) { patterns ->
        patterns.map(String::pathGlobToRegex)
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)

        if (regularClass.source?.kind !is KtRealSourceElementKind || regularClass.name.isSpecial) {
            return
        }
        // skip unnamed companion objects whose synthetic name is not present in source
        if (lightTree != null && regularClass.rawIdentifierText(lightTree) == null) {
            return
        }

        val name = regularClass.name.asString()
        val forbiddenEntries = forbiddenName.filter { name.matches(it) }
        if (forbiddenEntries.isEmpty()) {
            return
        }

        val message = "Class name $name is forbidden as it matches: ${forbiddenEntries.joinToString(", ")}"
        report(Finding(Entity.atName(regularClass, fileContext), message))
    }
}
