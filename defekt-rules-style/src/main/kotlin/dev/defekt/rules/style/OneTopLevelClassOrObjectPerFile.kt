package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule enforces that each Kotlin source file contains at most one top-level type declaration.
 * Top-level functions and properties do not count toward this limit. Nested classes, interfaces, objects,
 * companion objects, and local classes are ignored.
 *
 * Note: This rule is stricter than Kotlin's official coding conventions, which encourage placing multiple
 * declarations (classes, top-level functions, or properties) in the same source file. This rule is disabled
 * by default. See https://kotlinlang.org/docs/coding-conventions.html#source-file-organization
 *
 * <noncompliant>
 * class User
 *
 * interface UserRepository
 * </noncompliant>
 *
 * <compliant>
 * class User {
 *     class Address
 *
 *     companion object
 * }
 * </compliant>
 */
class OneTopLevelClassOrObjectPerFile(config: Config) :
    Rule(config, "Each Kotlin source file should declare at most one top-level type.") {

    // direct file declarations are inspected read-only to count top-level types
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitFile(file: FirFile) {
        val topLevelTypes = file.declarations.filterIsInstance<FirRegularClass>()

        if (topLevelTypes.size > 1) {
            report(
                Finding(
                    entity = Entity.atName(topLevelTypes[1], fileContext),
                    message = "The file contains ${topLevelTypes.size} top-level type declarations. " +
                        "Each file may contain only one top-level type declaration.",
                )
            )
        }
    }
}
