package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.rules.naming.util.rawIdentifierText
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Reports class or object names that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
@Alias("ClassName")
class ClassNaming(config: Config) :
    Rule(config, "A class or object name should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val classPattern: Regex by config("[A-Z][a-zA-Z0-9]*") { it.toRegex() }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        super.visitRegularClass(regularClass)

        if (regularClass.source?.kind !is KtRealSourceElementKind || regularClass.name.isSpecial) {
            return
        }
        // skip unnamed companion objects whose synthetic name is not present in source
        if (lightTree != null && regularClass.rawIdentifierText(lightTree) == null) {
            return
        }

        if (!regularClass.name.asString().matches(classPattern)) {
            report(
                Finding(
                    Entity.atName(regularClass, fileContext),
                    message = "Class and Object names should match the pattern: $classPattern",
                ),
            )
        }
    }

    companion object {
        const val CLASS_PATTERN = "classPattern"
    }
}
