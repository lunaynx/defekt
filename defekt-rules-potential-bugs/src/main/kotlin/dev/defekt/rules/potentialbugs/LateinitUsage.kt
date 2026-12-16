package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isLateInit
import dev.defekt.fir.utils.isObject
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass

/**
 * Reports usages of the lateinit modifier.
 *
 * Using lateinit for property initialization can be error-prone and the actual initialization is not
 * guaranteed. Try using constructor injection or delegation to initialize properties.
 *
 * <noncompliant>
 * class Foo {
 *     private lateinit var i1: Int
 *     lateinit var i2: Int
 * }
 * </noncompliant>
 */
class LateinitUsage(config: Config) :
    Rule(
        config,
        "Usage of `lateinit` detected. Using `lateinit` for property initialization " +
            "is error prone, try using constructor injection or delegation.",
    ) {

    @Configuration("Allows you to disable the rule for a list of classes")
    private val ignoreOnClassesPattern: Regex by config("", String::toRegex)

    init {
        // compile pattern eagerly so invalid regexes fail with PatternSyntaxException before FIR analysis wraps them
        val _ = ignoreOnClassesPattern
    }

    private val enclosingClassNames = ArrayDeque<String>()

    override fun preVisit(root: FirFile) {
        enclosingClassNames.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        val isNamedClass = !regularClass.isObject
        if (isNamedClass) {
            enclosingClassNames.addLast(regularClass.name.asString())
        }
        try {
            super.visitRegularClass(regularClass)
        } finally {
            if (isNamedClass) {
                val _ = enclosingClassNames.removeLast()
            }
        }
    }

    override fun visitProperty(property: FirProperty) {
        if (property.isLateInit) {
            val ignored = enclosingClassNames.lastOrNull()?.matches(ignoreOnClassesPattern) == true
            if (!ignored) {
                report(property, "Usages of lateinit should be avoided.")
            }
        }
        super.visitProperty(property)
    }
}
