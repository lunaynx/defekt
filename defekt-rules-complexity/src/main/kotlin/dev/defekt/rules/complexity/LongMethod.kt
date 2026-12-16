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
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import java.util.IdentityHashMap

/**
 * Methods should have one responsibility. Long methods can indicate that a method handles too many cases at once.
 * Prefer smaller methods with clear names that describe their functionality clearly.
 *
 * Extract parts of the functionality of long methods into separate, smaller methods.
 */
@ActiveByDefault(since = "1.0.0")
class LongMethod(config: Config) :
    Rule(
        config,
        "One method should have one responsibility. Long methods tend to handle many things at once. " +
            "Prefer smaller methods to make them easier to understand.",
    ) {

    @Configuration("number of lines in a method that are allowed at maximum")
    private val allowedLines: Int by config(defaultValue = 60)

    private val functionToBodyLines = IdentityHashMap<FirNamedFunction, Int>()
    private val directNestedFunctionLines = IdentityHashMap<FirNamedFunction, Int>()
    private val nestedFunctions = IdentityHashMap<FirNamedFunction, Boolean>()
    private val enclosingFunctions = ArrayDeque<FirNamedFunction>()

    override fun preVisit(root: FirFile) {
        functionToBodyLines.clear()
        directNestedFunctionLines.clear()
        nestedFunctions.clear()
        enclosingFunctions.clear()
    }

    override fun postVisit(root: FirFile) {
        for ((function, bodyLines) in functionToBodyLines) {
            val isNested = nestedFunctions[function] == true
            val lines = if (isNested) {
                bodyLines
            } else {
                bodyLines - (directNestedFunctionLines[function] ?: 0)
            }
            if (lines > allowedLines) {
                report(
                    Finding(
                        Entity.atName(function, fileContext),
                        "The function ${function.name} is too long ($lines). " +
                            "The maximum length is $allowedLines.",
                    ),
                )
            }
        }
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (namedFunction.source?.kind != KtRealSourceElementKind) {
            super.visitNamedFunction(namedFunction)
            return
        }
        val tree = lightTree
        val bodyLines = if (tree != null) {
            namedFunction.body?.linesOfCode(tree) ?: 0
        } else {
            0
        }
        val fullLines = if (tree != null) namedFunction.linesOfCode(tree) else 0
        val parent = enclosingFunctions.lastOrNull()
        functionToBodyLines[namedFunction] = bodyLines
        if (parent != null) {
            nestedFunctions[namedFunction] = true
            directNestedFunctionLines[parent] = (directNestedFunctionLines[parent] ?: 0) + fullLines
        }

        enclosingFunctions.addLast(namedFunction)
        super.visitNamedFunction(namedFunction)
        val _ = enclosingFunctions.removeLast()
    }
}
