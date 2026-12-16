package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * Reports package names that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
@Alias("PackageName")
class PackageNaming(config: Config) :
    Rule(config, "Package names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val packagePattern: Regex by config("""[a-z]+(\.[a-z][A-Za-z0-9]*)*""") { it.toRegex() }

    override fun visitFile(file: FirFile) {
        val directive = file.packageDirective
        val name = directive.packageFqName.asString()
        if (name.isNotEmpty() && !name.matches(packagePattern)) {
            report(
                Finding(
                    Entity.from(directive, fileContext),
                    message = "Package name should match the pattern: $packagePattern",
                ),
            )
        }
    }

    companion object {
        const val PACKAGE_PATTERN = "packagePattern"
    }
}
