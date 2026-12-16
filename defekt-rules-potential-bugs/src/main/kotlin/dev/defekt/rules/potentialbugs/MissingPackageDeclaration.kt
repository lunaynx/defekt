package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Rule
import org.jetbrains.kotlin.fir.declarations.FirFile

/**
 * Reports when the package declaration is missing.
 */
class MissingPackageDeclaration(config: Config) : Rule(config, "Kotlin source files should define a package.") {

    override fun visitFile(file: FirFile) {
        if (file.packageDirective.packageFqName.isRoot) {
            report(file, "The file does not contain a package declaration.")
        }
    }
}
