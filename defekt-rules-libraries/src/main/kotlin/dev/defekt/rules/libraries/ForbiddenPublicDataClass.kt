package dev.defekt.rules.libraries

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isData
import dev.defekt.fir.utils.isInternal
import dev.defekt.fir.utils.isPrivate
import dev.defekt.fir.utils.pathGlobToRegex
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Data classes are bad for binary compatibility in public APIs. Avoid using them.
 *
 * This rule is aimed at library maintainers. If you are developing a final application you can ignore this issue.
 *
 * More info: [Public API challenges in Kotlin](https://jakewharton.com/public-api-challenges-in-kotlin/)
 *
 * <noncompliant>
 * data class C(val a: String) // violation: public data class
 * </noncompliant>
 *
 * <compliant>
 * internal data class C(val a: String)
 * </compliant>
 */
@ActiveByDefault(since = "1.16.0")
class ForbiddenPublicDataClass(config: Config) :
    Rule(config, "The data classes are bad for the binary compatibility in public APIs. Avoid to use it.") {

    @Configuration(
        "Ignores classes in packages matched by these simple glob patterns. Each pattern is matched against " +
            "the package name. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns).",
    )
    private val ignorePackages: List<Regex> by config(listOf("*.internal", "*.internal.*")) { packages ->
        packages.distinct().map(String::pathGlobToRegex)
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        val packageName = currentFile.packageDirective.packageFqName.asString()

        if (packageName.isNotEmpty() && ignorePackages.any { it.matches(packageName) }) {
            return
        }

        val isPublicOrProtected = !regularClass.isInternal && !regularClass.isPrivate
        if (isPublicOrProtected) {
            if (regularClass.isData) {
                report(Finding(Entity.atName(regularClass, fileContext), "Don't use data class"))
            }
            super.visitRegularClass(regularClass)
        }
    }
}
