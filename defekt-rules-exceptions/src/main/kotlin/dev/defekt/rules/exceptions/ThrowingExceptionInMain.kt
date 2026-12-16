package dev.defekt.rules.exceptions

import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.classId
import dev.defekt.fir.utils.hasAnnotation
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isPublic
import dev.defekt.fir.utils.isString
import dev.defekt.fir.utils.isTopLevel
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.types.arrayElementType
import org.jetbrains.kotlin.fir.types.coneTypeOrNull
import org.jetbrains.kotlin.fir.types.isUnit
import org.jetbrains.kotlin.fir.types.type
import org.jetbrains.kotlin.fir.visitors.FirVisitorVoid
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * This rule reports all exceptions that are thrown in a `main` method.
 * An exception should only be thrown if it can be handled by a "higher" function.
 *
 * <noncompliant>
 * fun main(args: Array<String>) {
 *     // ...
 *     throw IOException() // exception should not be thrown here
 * }
 * </noncompliant>
 */
class ThrowingExceptionInMain(config: Config) : Rule(config, "The main method should not throw an exception.") {

    private val enclosingClasses = ArrayDeque<FirRegularClass>()

    override fun preVisit(root: FirFile) {
        enclosingClasses.clear()
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        visitElement(regularClass)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitNamedFunction(namedFunction: FirNamedFunction) {
        if (isRunnableMainFunction(namedFunction) && containsThrowExpression(namedFunction.body)) {
            report(Finding(Entity.atName(namedFunction, fileContext), description))
        }
        visitElement(namedFunction)
    }

    private fun isRunnableMainFunction(function: FirNamedFunction): Boolean {
        if (function.name.asString() != "main") return false
        if (!function.isPublic || function.receiverParameter != null) return false

        val isTopLevelOrJvmStaticObject = function.isTopLevel ||
            (enclosingClasses.lastOrNull()?.isObject == true && function.hasAnnotation(JVM_STATIC_FQ_NAME, session))
        if (!isTopLevelOrJvmStaticObject) return false

        val returnType = function.returnTypeRef.coneTypeOrNull
        if (returnType != null && !returnType.isUnit) return false

        val params = function.valueParameters
        if (params.isEmpty()) return true
        if (params.size != 1) return false

        val param = params.single()
        val paramType = param.returnTypeRef.coneTypeOrNull ?: return false
        return if (param.isVararg) {
            paramType.arrayElementType()?.isString(session) == true
        } else {
            paramType.classId == StandardClassIds.Array &&
                paramType.typeArguments.singleOrNull()?.type?.isString(session) == true
        }
    }

    private fun containsThrowExpression(element: FirElement?): Boolean {
        if (element == null) return false
        var found = false
        element.accept(
            object : FirVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    if (!found) {
                        element.acceptChildren(this)
                    }
                }

                override fun visitThrowExpression(throwExpression: FirThrowExpression) {
                    found = true
                }
            },
        )
        return found
    }

    companion object {
        private const val JVM_STATIC_FQ_NAME = "kotlin.jvm.JvmStatic"
    }
}
