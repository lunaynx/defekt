package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isData
import org.jetbrains.kotlin.fir.declarations.DirectDeclarationsAccess
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * This rule reports mutable properties inside data classes.
 *
 * Data classes should mainly be used to store immutable data. This rule assumes that they should not contain any
 * mutable properties.
 *
 * <noncompliant>
 * data class MutableDataClass(var i: Int) {
 *     var s: String? = null
 * }
 * </noncompliant>
 *
 * <compliant>
 * data class ImmutableDataClass(
 *     val i: Int,
 *     val s: String?
 * )
 * </compliant>
 */
class DataClassShouldBeImmutable(config: Config) :
    Rule(
        config,
        "Data classes should mainly be immutable and should not have any side effects " +
            "(To copy an object altering some of its properties use the copy function).",
    ) {

    // direct declarations are read to inspect properties declared directly on this data class
    @OptIn(DirectDeclarationsAccess::class)
    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isData) {
            val className = regularClass.name.asString()
            regularClass.declarations
                .filterIsInstance<FirProperty>()
                .filter {
                    it.isVar &&
                        it.origin == FirDeclarationOrigin.Source &&
                        it.source != null
                }
                .forEach { property ->
                    report(
                        Finding(
                            Entity.from(property, fileContext),
                            "The data class $className contains a mutable property. " +
                                "The offending property is called ${property.name.asString()}",
                        ),
                    )
                }
        }
        super.visitRegularClass(regularClass)
    }
}
