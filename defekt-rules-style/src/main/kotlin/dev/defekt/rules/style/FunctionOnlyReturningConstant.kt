package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isActual
import dev.defekt.fir.utils.isInterface
import dev.defekt.fir.utils.isOpen
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.pathGlobToRegex
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirClass
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall

/**
 * A function that only returns a single constant can be misleading. Instead, prefer declaring the constant
 * as a `const val`.
 *
 * <noncompliant>
 * fun functionReturningConstantString() = "1"
 * </noncompliant>
 *
 * <compliant>
 * const val constantString = "1"
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class FunctionOnlyReturningConstant(config: Config) :
    Rule(config, "A function that only returns a constant is misleading. Consider declaring a constant instead.") {

    @Configuration("if overridden functions should be ignored")
    private val ignoreOverridableFunction: Boolean by config(true)

    @Configuration("if actual functions should be ignored")
    private val ignoreActualFunction: Boolean by config(true)

    @Configuration(
        "Simple glob patterns for function names to exclude from this rule. " +
            "See the [simple glob syntax](https://detekt.dev/docs/next/introduction/glob-patterns#simple-patterns).",
    )
    private val excludedFunctions: List<Regex> by config(emptyList<String>()) { it.map(String::pathGlobToRegex) }

    private val enclosingClasses: ArrayDeque<FirClass> = ArrayDeque()

    override fun preVisit(root: FirFile) {
        enclosingClasses.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        super.visitRegularClass(regularClass)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (isNotIgnored(namedFunction) &&
            isNotExcluded(namedFunction) &&
            isReturningAConstant(namedFunction)
        ) {
            report(
                Finding(
                    Entity.atName(namedFunction, fileContext),
                    "${namedFunction.name.asString()} is returning a constant. Prefer declaring a constant instead.",
                ),
            )
        }
        super.visitNamedFunction(namedFunction)
    }

    private fun isNotIgnored(function: FirNamedFunction): Boolean =
        checkOverridableFunction(function) && checkActualFunction(function)

    private fun checkOverridableFunction(function: FirNamedFunction): Boolean =
        if (ignoreOverridableFunction) {
            !function.isOverride && !function.isOpen && enclosingClasses.lastOrNull()?.isInterface != true
        } else {
            true
        }

    private fun checkActualFunction(function: FirNamedFunction): Boolean =
        if (ignoreActualFunction) {
            !function.isActual
        } else {
            true
        }

    private fun isNotExcluded(function: FirNamedFunction): Boolean = function.name.asString() !in excludedFunctions

    private fun isReturningAConstant(function: FirNamedFunction): Boolean {
        val statements = function.body?.statements ?: return false
        val singleStatement = statements.singleOrNull() ?: return false
        val returnedExpression = (singleStatement as? FirReturnExpression)?.result ?: singleStatement
        return isConstantExpression(returnedExpression as? FirExpression)
    }

    private fun isConstantExpression(expression: FirExpression?): Boolean {
        if (expression == null) return false
        if (expression is FirLiteralExpression) return true
        if (expression is FirStringConcatenationCall) {
            val tree = lightTree
            val source = expression.source
            if (tree != null && source != null) {
                return !hasInterpolation(source.lighterASTNode)
            }
            return expression.argumentList.arguments.all { it is FirLiteralExpression }
        }
        return false
    }

    private fun hasInterpolation(node: LighterASTNode): Boolean {
        val tree = lightTree ?: return false
        var found = false
        tree.walk(node) { child ->
            if (!found &&
                (child.tokenType == KtNodeTypes.LONG_STRING_TEMPLATE_ENTRY ||
                    child.tokenType == KtNodeTypes.SHORT_STRING_TEMPLATE_ENTRY)
            ) {
                found = true
            }
        }
        return found
    }
}

private operator fun Iterable<Regex>.contains(input: String?): Boolean = input != null && any { it.matches(input) }
