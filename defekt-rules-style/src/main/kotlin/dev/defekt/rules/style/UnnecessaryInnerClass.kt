package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.isInner
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.types.resolvedType
import org.jetbrains.kotlin.name.ClassId

/**
 * This rule reports unnecessary inner classes. Nested classes that do not access members from the outer class do
 * not require the `inner` qualifier.
 *
 * <noncompliant>
 * class A {
 *     val foo = "BAR"
 *
 *     inner class B {
 *         val fizz = "BUZZ"
 *
 *         fun printFizz() {
 *             println(fizz)
 *         }
 *     }
 * }
 * </noncompliant>
 */
class UnnecessaryInnerClass(config: Config) :
    Rule(
        config,
        "The 'inner' qualifier is unnecessary."
    ) {

    private val candidateClassToParentClasses = mutableMapOf<FirRegularClass, List<FirRegularClass>>()
    private val classChain = ArrayDeque<FirRegularClass>()

    override fun preVisit(root: FirFile) {
        candidateClassToParentClasses.clear()
        classChain.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        if (regularClass.isInner) {
            candidateClassToParentClasses[regularClass] = classChain.asReversed().toList()
        }
        classChain.addLast(regularClass)

        // visit the class body to determine whether it contains any references to outer class members
        super.visitRegularClass(regularClass)

        val klassParent = candidateClassToParentClasses[regularClass]?.firstOrNull()
        if (
            regularClass.isInner &&
            candidateClassToParentClasses.containsKey(regularClass) &&
            // parent class is null or not inner or does not require to be inner
            (klassParent == null || !klassParent.isInner || candidateClassToParentClasses.containsKey(klassParent))
        ) {
            report(
                Finding(
                    Entity.from(regularClass, fileContext),
                    "Class '${regularClass.name.asString()}' does not require `inner` keyword.",
                )
            )
            val _ = candidateClassToParentClasses.remove(regularClass)
        }
        val _ = classChain.removeLast()
    }

    override fun visitThisReceiverExpression(thisReceiverExpression: FirThisReceiverExpression) {
        super.visitThisReceiverExpression(thisReceiverExpression)
        checkForOuterUsage { thisReceiverExpression.resolvedType.classId }
    }

    private fun checkForOuterUsage(getTargetClassId: () -> ClassId?) {
        val currentClass = classChain.lastOrNull() ?: return
        val parentClasses = candidateClassToParentClasses[currentClass] ?: return

        val targetClassId = getTargetClassId() ?: return
        // if class A -> inner class B -> inner class C and C uses A, both B and C must remain inner
        val index = parentClasses.indexOfFirst { it.symbol.classId == targetClassId }
        if (index >= 0) {
            val _ = candidateClassToParentClasses.remove(currentClass)
            parentClasses.subList(0, index).forEach { parent ->
                val _ = candidateClassToParentClasses.remove(parent)
            }
        }
    }
}
