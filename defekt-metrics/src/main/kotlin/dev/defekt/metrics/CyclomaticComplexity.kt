package dev.defekt.metrics

import dev.defekt.fir.utils.argumentListExpressions
import dev.defekt.fir.utils.isIfExpression
import dev.defekt.fir.utils.isLambdaExpression
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirBreakExpression
import org.jetbrains.kotlin.fir.expressions.FirContinueExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.impl.FirElseIfTrueCondition
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid

/**
 * Counts the cyclomatic complexity of FIR elements.
 */
class CyclomaticComplexity(private val config: Config) : FirVisitorVoid() {

    /**
     * Configuration options controlling how [CyclomaticComplexity] counts constructs.
     */
    class Config(
        var ignoreSimpleWhenEntries: Boolean = false,
        var ignoreNestingFunctions: Boolean = false,
        var ignoreLocalFunctions: Boolean = false,
        var nestingFunctions: Set<String> = DEFAULT_NESTING_FUNCTIONS,
    )

    /**
     * Accumulated cyclomatic complexity score.
     */
    var complexity: Int = 0
        private set

    private var insideObjectLiteralDepth: Int = 0
    private var insideNamedFunctionDepth: Int = 0

    override fun visitElement(element: FirElement) {
        element.acceptChildren(this)
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        insideObjectLiteralDepth++
        anonymousObject.acceptChildren(this)
        insideObjectLiteralDepth--
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (insideObjectLiteralDepth > 0) return
        complexity++
        val isLocalFunction = insideNamedFunctionDepth > 0
        if (!isLocalFunction || !config.ignoreLocalFunctions) {
            insideNamedFunctionDepth++
            namedFunction.acceptChildren(this)
            insideNamedFunctionDepth--
        }
    }

    override fun visitBooleanOperatorExpression(booleanOperatorExpression: FirBooleanOperatorExpression) {
        complexity++
        booleanOperatorExpression.acceptChildren(this)
    }

    override fun visitElvisExpression(elvisExpression: FirElvisExpression) {
        complexity++
        elvisExpression.acceptChildren(this)
    }

    override fun visitContinueExpression(continueExpression: FirContinueExpression) {
        complexity++
        continueExpression.acceptChildren(this)
    }

    override fun visitBreakExpression(breakExpression: FirBreakExpression) {
        complexity++
        breakExpression.acceptChildren(this)
    }

    override fun visitWhileLoop(whileLoop: FirWhileLoop) {
        complexity++
        whileLoop.acceptChildren(this)
    }

    override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
        complexity++
        doWhileLoop.acceptChildren(this)
    }

    override fun visitWhenExpression(whenExpression: FirWhenExpression) {
        if (whenExpression.isIfExpression) {
            complexity += whenExpression.branches.count { it.condition !is FirElseIfTrueCondition }.coerceAtLeast(1)
        } else {
            val matchingCount = if (config.ignoreSimpleWhenEntries) {
                whenExpression.branches.count { it.result.source?.elementType == KtNodeTypes.BLOCK }
            } else {
                whenExpression.branches.size
            }
            complexity += if (config.ignoreSimpleWhenEntries && matchingCount == 0) 1 else matchingCount
        }
        whenExpression.acceptChildren(this)
    }

    override fun visitTryExpression(tryExpression: FirTryExpression) {
        complexity += tryExpression.catches.size
        tryExpression.acceptChildren(this)
    }

    override fun visitFunctionCall(functionCall: FirFunctionCall) {
        if (!config.ignoreNestingFunctions && functionCall.calleeReference.name.asString() in config.nestingFunctions) {
            val hasLambdaBody = functionCall.argumentListExpressions()
                .filterIsInstance<FirAnonymousFunctionExpression>()
                .any { it.isLambdaExpression && it.anonymousFunction.body != null }
            if (hasLambdaBody) {
                complexity++
            }
        }
        functionCall.acceptChildren(this)
    }

    companion object {

        /**
         * Default scope/iteration functions whose lambda arguments increment cyclomatic complexity.
         */
        val DEFAULT_NESTING_FUNCTIONS: Set<String> = setOf(
            "run",
            "let",
            "apply",
            "with",
            "also",
            "use",
            "forEach",
            "isNotNull",
            "ifNull",
        )

        /**
         * Calculates the cyclomatic complexity of [element] using optional [configure] overrides.
         */
        fun calculate(element: FirElement, configure: (Config.() -> Unit)? = null): Int {
            val config = Config()
            configure?.invoke(config)
            val visitor = CyclomaticComplexity(config)
            element.accept(visitor)
            return visitor.complexity
        }
    }
}
