package dev.defekt.rules.naming

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Alias
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirEnumEntry

/**
 * Reports enum names that do not follow the specified naming convention.
 */
@ActiveByDefault(since = "1.0.0")
@Alias("EnumEntryName")
class EnumNaming(config: Config) :
    Rule(config, "Enum names should follow the naming convention set in detekt's configuration.") {

    @Configuration("naming pattern")
    private val enumEntryPattern: Regex by config("[A-Z][_a-zA-Z0-9]*") { it.toRegex() }

    override fun visitEnumEntry(enumEntry: FirEnumEntry) {
        super.visitEnumEntry(enumEntry)

        if (enumEntry.source?.kind !is KtRealSourceElementKind) {
            return
        }
        if (!enumEntry.name.asString().matches(enumEntryPattern)) {
            report(
                Finding(
                    Entity.atName(enumEntry, fileContext),
                    message = "Enum entry names should match the pattern: $enumEntryPattern",
                ),
            )
        }
    }

    companion object {
        const val ENUM_PATTERN = "enumEntryPattern"
    }
}
