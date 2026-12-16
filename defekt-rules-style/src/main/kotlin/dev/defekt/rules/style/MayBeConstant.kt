package dev.defekt.rules.style

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.isActual
import dev.defekt.fir.utils.isConst
import dev.defekt.fir.utils.isLocal
import dev.defekt.fir.utils.isObject
import dev.defekt.fir.utils.isOverride
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtNodeTypes
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirAnonymousObject
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.declarations.FirFunction
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirRegularClass
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassIdSafe
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.types.ConstantValueKind

/**
 * This rule identifies and reports properties (`val`) that may be `const val` instead.
 * Using `const val` can lead to better performance of the resulting bytecode as well as better interoperability with
 * Java.
 *
 * <noncompliant>
 * val myConstant = "abc"
 * </noncompliant>
 *
 * <compliant>
 * const val MY_CONSTANT = "abc"
 * </compliant>
 */
@ActiveByDefault(since = "1.2.0")
class MayBeConstant(config: Config) : Rule(config, "Usage of `vals` that can be `const val` detected.") {

    private val containerStack = ArrayDeque<ContainerKind>()

    override fun preVisit(root: FirFile) {
        containerStack.clear()
    }

    override fun visitFile(file: FirFile) {
        containerStack.addLast(ContainerKind.TOP_LEVEL)
        try {
            super.visitFile(file)
        } finally {
            val _ = containerStack.removeLast()
        }
    }

    override fun visitRegularClass(regularClass: FirRegularClass) {
        val kind = if (regularClass.isObject) ContainerKind.OBJECT else ContainerKind.OTHER
        containerStack.addLast(kind)
        try {
            super.visitRegularClass(regularClass)
        } finally {
            val _ = containerStack.removeLast()
        }
    }

    override fun visitAnonymousObject(anonymousObject: FirAnonymousObject) {
        containerStack.addLast(ContainerKind.OTHER)
        try {
            super.visitAnonymousObject(anonymousObject)
        } finally {
            val _ = containerStack.removeLast()
        }
    }

    override fun visitFunction(function: FirFunction) {
        containerStack.addLast(ContainerKind.OTHER)
        try {
            super.visitFunction(function)
        } finally {
            val _ = containerStack.removeLast()
        }
    }

    override fun visitAnonymousFunction(anonymousFunction: FirAnonymousFunction) {
        containerStack.addLast(ContainerKind.OTHER)
        try {
            super.visitAnonymousFunction(anonymousFunction)
        } finally {
            val _ = containerStack.removeLast()
        }
    }

    override fun visitProperty(property: FirProperty) {
        if (property.canBeConst()) {
            report(
                Finding(
                    Entity.atName(property, fileContext),
                    "${property.name} can be a `const val`.",
                ),
            )
        }
        super.visitProperty(property)
    }

    private fun FirProperty.canBeConst(): Boolean {
        if (cannotBeConstant() || !isInEligibleContainer() || hasDisallowedAnnotations()) {
            return false
        }
        val init = initializer ?: return false
        return init.isConstantExpression()
    }

    private fun FirProperty.cannotBeConstant(): Boolean =
        isLocal ||
            isVar ||
            isActual ||
            hasExplicitGetter() ||
            isConst ||
            isOverride

    private fun FirProperty.hasExplicitGetter(): Boolean =
        getter?.source?.kind == KtRealSourceElementKind

    private fun isInEligibleContainer(): Boolean =
        when (containerStack.lastOrNull()) {
            ContainerKind.TOP_LEVEL, ContainerKind.OBJECT -> true
            else -> false
        }

    private fun FirProperty.hasDisallowedAnnotations(): Boolean {
        val realAnnotations = buildList {
            annotations.filterTo(this) { it.source?.kind == KtRealSourceElementKind }
            backingField?.annotations?.filterTo(this) { it.source?.kind == KtRealSourceElementKind }
        }
        if (realAnnotations.isEmpty()) return false
        return realAnnotations.none { annotation ->
            annotation.toAnnotationClassIdSafe(session)?.asFqNameString() == JVM_FIELD_FQ_NAME
        }
    }

    private fun FirExpression.isConstantExpression(): Boolean =
        when (this) {
            is FirLiteralExpression -> kind in CONST_LITERAL_KINDS
            is FirPropertyAccessExpression -> isUnqualifiedConstReference()
            is FirFunctionCall -> isConstantBinaryExpression()
            else -> false
        }

    private fun FirPropertyAccessExpression.isUnqualifiedConstReference(): Boolean {
        if (explicitReceiver != null) return false
        val propertySymbol = resolvedCallableSymbol() as? FirPropertySymbol ?: return false
        return propertySymbol.resolvedStatus.isConst
    }

    private fun FirFunctionCall.isConstantBinaryExpression(): Boolean {
        if (source?.elementType != KtNodeTypes.BINARY_EXPRESSION) return false
        if (calleeReference.name.asString() !in BINARY_OPERATOR_NAMES) return false
        val left = explicitReceiver ?: return false
        val right = argumentList.arguments.singleOrNull() ?: return false
        return left.isConstantExpression() && right.isConstantExpression()
    }

    private enum class ContainerKind {
        TOP_LEVEL,
        OBJECT,
        OTHER,
    }

    companion object {
        private const val JVM_FIELD_FQ_NAME = "kotlin.jvm.JvmField"
        private val BINARY_OPERATOR_NAMES = setOf("plus", "minus", "times", "div", "rem")
        private val CONST_LITERAL_KINDS = setOf(
            ConstantValueKind.Boolean,
            ConstantValueKind.Char,
            ConstantValueKind.Byte,
            ConstantValueKind.Short,
            ConstantValueKind.Int,
            ConstantValueKind.Long,
            ConstantValueKind.IntegerLiteral,
            ConstantValueKind.Float,
            ConstantValueKind.Double,
            ConstantValueKind.String,
        )
    }
}
