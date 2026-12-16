package dev.defekt.rules.complexity

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.metrics.linesOfCode
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import java.util.IdentityHashMap

/**
 * This rule reports large classes. Classes should generally have one responsibility. Large classes can indicate that
 * the class does instead handle multiple responsibilities. Instead of doing many things at once prefer to
 * split up large classes into smaller classes. These smaller classes are then easier to understand and handle less
 * things.
 */
@ActiveByDefault(since = "1.0.0")
class LargeClass(config: Config) :
    Rule(
        config,
        "One class should have one responsibility. Large classes tend to handle many things at once. " +
            "Split up large classes into smaller classes that are easier to understand.",
    ) {

    @Configuration("The maximum number of lines allowed per class.")
    private val allowedLines: Int by config(defaultValue = 600)

    private val classToLinesCache = IdentityHashMap<FirRegularClass, Int>()
    private val directNestedLines = IdentityHashMap<FirRegularClass, Int>()
    private val enclosingClasses = ArrayDeque<FirRegularClass>()

    override fun preVisit(root: FirFile) {
        classToLinesCache.clear()
        directNestedLines.clear()
        enclosingClasses.clear()
    }

    override fun postVisit(root: FirFile) {
        for ((clazz, lines) in classToLinesCache) {
            val netLines = lines - (directNestedLines[clazz] ?: 0)
            if (netLines > allowedLines) {
                report(
                    Finding(
                        Entity.atName(clazz, fileContext),
                        "Class ${clazz.name} is too large. Consider splitting it into smaller pieces.",
                    ),
                )
            }
        }
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.source?.kind != KtRealSourceElementKind) {
            super.visitRegularClass(regularClass)
            return
        }
        val lines = lightTree?.let { regularClass.linesOfCode(it) } ?: 0
        classToLinesCache[regularClass] = lines
        enclosingClasses.lastOrNull()?.let { parent ->
            directNestedLines[parent] = (directNestedLines[parent] ?: 0) + lines
        }

        enclosingClasses.addLast(regularClass)
        super.visitRegularClass(regularClass)
        val _ = enclosingClasses.removeLast()
    }
}
