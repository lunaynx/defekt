package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isAnnotationClass
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.com.intellij.lang.LighterASTNode
import org.jetbrains.kotlin.fir.declarations.FirConstructor
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirNamedArgumentExpression
import org.jetbrains.kotlin.fir.expressions.FirVarargArgumentsExpression
import org.jetbrains.kotlin.fir.expressions.arguments

/**
 * This rule detects annotations which use the arrayOf(...) syntax instead of the array literal [...] syntax.
 * The latter should be preferred as it is more readable.
 *
 * <noncompliant>
 * @@PositiveCase(arrayOf("..."))
 * </noncompliant>
 *
 * <compliant>
 * @@NegativeCase(["..."])
 * </compliant>
 */
@ActiveByDefault(since = "1.21.0")
class UseArrayLiteralsInAnnotations(config: Config) :
    Rule(
        config,
        "Array literals [...] should be preferred as they are more readable than `arrayOf(...)` expressions.",
    ) {

    private val enclosingClasses = ArrayDeque<FirRegularClass>()

    override fun visitRegularClass(regularClass: FirRegularClass) {
        enclosingClasses.addLast(regularClass)
        super.visitRegularClass(regularClass)
        val _ = enclosingClasses.removeLast()
    }

    override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
        checkAnnotation(annotationCall)
        super.visitAnnotationCall(annotationCall)
    }

    override fun visitAnnotation(annotation: FirAnnotation) {
        if (annotation !is FirAnnotationCall) {
            checkAnnotation(annotation)
        }
        super.visitAnnotation(annotation)
    }

    override fun visitConstructor(constructor: FirConstructor) {
        if (constructor.isPrimary && enclosingClasses.lastOrNull()?.isAnnotationClass == true) {
            for (parameter in constructor.valueParameters) {
                val defaultValue = parameter.defaultValue ?: continue
                if (defaultValue.isArrayOfFunctionCall()) {
                    report(Finding(Entity.from(defaultValue, fileContext), description))
                }
            }
        }
        super.visitConstructor(constructor)
    }

    private fun checkAnnotation(annotation: FirAnnotation) {
        val tree = lightTree
        val source = annotation.source
        if (tree != null && source != null && source.kind == KtRealSourceElementKind) {
            val argList = findValueArgumentList(source.lighterASTNode) ?: return
            for (valueArg in tree.childrenOfType(argList, KtNodeTypes.VALUE_ARGUMENT)) {
                val callNode = tree.firstChildOfType(valueArg, KtNodeTypes.CALL_EXPRESSION) ?: continue
                if (isArrayOfCallNode(callNode)) {
                    report(Finding(Entity.from(valueArg, fileContext), description))
                }
            }
            return
        }

        val arguments = if (annotation is FirAnnotationCall) {
            annotation.argumentList.arguments
        } else {
            annotation.argumentMapping.mapping.values.toList()
        }
        for (argument in arguments) {
            val unwrapped = when (argument) {
                is FirNamedArgumentExpression -> argument.expression
                is FirVarargArgumentsExpression -> continue
                else -> argument
            }
            if (unwrapped.isArrayOfFunctionCall()) {
                report(Finding(Entity.from(argument, fileContext), description))
            }
        }
    }

    private fun findValueArgumentList(annotationNode: LighterASTNode): LighterASTNode? {
        val tree = lightTree ?: return null
        tree.firstChildOfType(annotationNode, KtNodeTypes.VALUE_ARGUMENT_LIST)?.let { return it }
        val constructorCallee = tree.firstChildOfType(annotationNode, KtNodeTypes.CONSTRUCTOR_CALLEE)
        if (constructorCallee != null) {
            tree.firstChildOfType(constructorCallee, KtNodeTypes.VALUE_ARGUMENT_LIST)?.let { return it }
        }
        return null
    }

    private fun FirExpression.isArrayOfFunctionCall(): Boolean {
        val source = source
        if (lightTree != null && source != null && source.kind == KtRealSourceElementKind) {
            if (source.elementType == KtNodeTypes.CALL_EXPRESSION) {
                return isArrayOfCallNode(source.lighterASTNode)
            }
            return false
        }
        return this is FirFunctionCall && calleeReference.name.asString() in arrayOfFunctions
    }

    private fun isArrayOfCallNode(callNode: LighterASTNode): Boolean {
        val tree = lightTree ?: return false
        val callee = tree.firstChildOfType(callNode, KtNodeTypes.REFERENCE_EXPRESSION) ?: return false
        return tree.textOf(callee) in arrayOfFunctions
    }

    private companion object {
        private val arrayOfFunctions = listOf(
            "boolean",
            "char",
            "byte",
            "short",
            "int",
            "long",
            "float",
            "double",
            "ubyte",
            "ushort",
            "uint",
            "ulong",
        ).map { "${it}ArrayOf" }.toSet() + "arrayOf"
    }
}
