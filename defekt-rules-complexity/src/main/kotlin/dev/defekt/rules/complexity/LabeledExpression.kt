package dev.defekt.rules.complexity

import dev.defekt.api.Config
import dev.defekt.api.Configuration
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.api.config
import dev.defekt.fir.utils.isExtension
import dev.defekt.fir.utils.isInner
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.FirLabel
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirBreakExpression
import org.jetbrains.kotlin.fir.expressions.FirContinueExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSuperReceiverExpression
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop

/**
 * This rule reports labeled expressions. Expressions with labels generally increase complexity and worsen the
 * maintainability of the code. Refactor the violating code to not use labels instead.
 * Labeled expressions referencing an outer class with a label from an inner class are allowed, because there is no
 * way to get the instance of an outer class from an inner class in Kotlin.
 *
 * <noncompliant>
 * val range = listOf<String>("foo", "bar")
 * loop@ for (r in range) {
 *     if (r == "bar") break@loop
 *     println(r)
 * }
 *
 * class Outer {
 *     inner class Inner {
 *         fun f() {
 *             val i = this@Inner // referencing itself, use `this instead
 *         }
 *     }
 * }
 * </noncompliant>
 *
 * <compliant>
 * val range = listOf<String>("foo", "bar")
 * for (r in range) {
 *     if (r == "bar") break
 *     println(r)
 * }
 *
 * class Outer {
 *     inner class Inner {
 *         fun f() {
 *             val outer = this@Outer
 *         }
 *         fun Int.extend() {
 *             val inner = this@Inner // this would reference Int and not Inner
 *         }
 *     }
 * }
 * </compliant>
 */
class LabeledExpression(config: Config) :
    Rule(config, "Expression with labels increase complexity and affect maintainability.") {

    @Configuration("allows to provide a list of label names which should be ignored by this rule")
    private val ignoredLabels: List<String> by config(emptyList<String>()) { list ->
        list.map { it.removePrefix("*").removeSuffix("*") }
    }

    private val enclosingClasses = ArrayDeque<FirRegularClass>()
    private val enclosingFunctions = ArrayDeque<FirNamedFunction>()

    override fun preVisit(root: FirFile) {
        enclosingClasses.clear()
        enclosingFunctions.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        super.visitRegularClass(regularClass)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        enclosingFunctions.addLast(namedFunction)
        super.visitNamedFunction(namedFunction)
        val _ = enclosingFunctions.removeLast()
    }

    override fun visitWhileLoop(whileLoop: FirWhileLoop) {
        checkDeclaredLabel(whileLoop.label)
        super.visitWhileLoop(whileLoop)
    }

    override fun visitDoWhileLoop(doWhileLoop: FirDoWhileLoop) {
        checkDeclaredLabel(doWhileLoop.label)
        super.visitDoWhileLoop(doWhileLoop)
    }

    override fun visitAnonymousFunction(anonymousFunction: FirAnonymousFunction) {
        checkDeclaredLabel(anonymousFunction.label)
        super.visitAnonymousFunction(anonymousFunction)
    }

    override fun visitBreakExpression(breakExpression: FirBreakExpression) {
        checkJumpOrReceiverLabel(breakExpression.source, isThisExpression = false)
        super.visitBreakExpression(breakExpression)
    }

    override fun visitContinueExpression(continueExpression: FirContinueExpression) {
        checkJumpOrReceiverLabel(continueExpression.source, isThisExpression = false)
        super.visitContinueExpression(continueExpression)
    }

    override fun visitReturnExpression(returnExpression: FirReturnExpression) {
        checkJumpOrReceiverLabel(returnExpression.source, isThisExpression = false)
        super.visitReturnExpression(returnExpression)
    }

    override fun visitThisReceiverExpression(thisReceiverExpression: FirThisReceiverExpression) {
        checkJumpOrReceiverLabel(thisReceiverExpression.source, isThisExpression = true)
        super.visitThisReceiverExpression(thisReceiverExpression)
    }

    override fun visitSuperReceiverExpression(superReceiverExpression: FirSuperReceiverExpression) {
        checkJumpOrReceiverLabel(superReceiverExpression.source, isThisExpression = false)
        super.visitSuperReceiverExpression(superReceiverExpression)
    }

    private fun checkDeclaredLabel(label: FirLabel?) {
        val labelSource = label?.source ?: return
        if (labelSource.kind != KtRealSourceElementKind) return
        val name = label.name
        if (ignoredLabels.none { name.contains(it, ignoreCase = true) }) {
            report(Finding(Entity.from(labelSource, fileContext), description))
        }
    }

    private fun checkJumpOrReceiverLabel(source: KtSourceElement?, isThisExpression: Boolean) {
        if (source == null || source.kind != KtRealSourceElementKind) return
        val tree = lightTree ?: return
        val qualifier = tree.firstChildOfType(source.lighterASTNode, KtNodeTypes.LABEL_QUALIFIER) ?: return
        val labelName = extractLabelName(qualifier)
        if (labelName.isEmpty()) return
        if (isThisExpression && !isNotReferencingOuterClass(labelName)) return
        if (ignoredLabels.none { labelName.contains(it, ignoreCase = true) }) {
            report(Finding(Entity.from(qualifier, fileContext), description))
        }
    }

    private fun extractLabelName(qualifier: LighterASTNode): String {
        val text = lightTree?.textOf(qualifier)?.trim() ?: return ""
        return text.removePrefix("@").removeSuffix("@")
    }

    private fun isNotReferencingOuterClass(labelName: String): Boolean {
        val containingClass = enclosingClasses.lastOrNull() ?: return false
        val allowedNames = mutableListOf<String>()
        for (i in 0 until enclosingClasses.size - 1) {
            val _ = allowedNames.add(enclosingClasses[i].name.asString())
        }
        val canReferenceContaining = !containingClass.isInner ||
            enclosingFunctions.lastOrNull()?.isExtension == true
        if (canReferenceContaining) {
            val _ = allowedNames.add(containingClass.name.asString())
        }
        return labelName !in allowedNames
    }
}
