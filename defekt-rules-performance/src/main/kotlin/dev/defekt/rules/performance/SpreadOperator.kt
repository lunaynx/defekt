package dev.defekt.rules.performance

import dev.defekt.api.ActiveByDefault
import dev.defekt.api.Config
import dev.defekt.api.Entity
import dev.defekt.api.Finding
import dev.defekt.api.Rule
import dev.defekt.fir.utils.calleeSymbol
import dev.defekt.fir.utils.resolvedCallableSymbol
import org.jetbrains.kotlin.KtRealSourceElementKind
import org.jetbrains.kotlin.fir.declarations.FirFile
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.FirAnnotationCall
import org.jetbrains.kotlin.fir.expressions.FirCollectionLiteral
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirSpreadArgumentExpression
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.name.FqName

/**
 * In most cases using a spread operator causes a full copy of the array to be created before calling a method.
 * This has a very high performance penalty. Benchmarks showing this performance penalty can be seen here:
 * [Exploring Kotlin Hidden Costs - Part 1](https://bladecoder.medium.com/exploring-kotlins-hidden-costs-part-1-fbb9935d9b62)
 * [Exploring Kotlin Hidden Costs - Part 2](https://bladecoder.medium.com/exploring-kotlins-hidden-costs-part-2-324a4a50b70)
 * [Exploring Kotlin Hidden Costs - Part 3](https://bladecoder.medium.com/exploring-kotlins-hidden-costs-part-3-3bf6e0dbf0a4)
 *
 * The Kotlin compiler since v1.1.60 has an optimization that skips the array copy when an array constructor
 * function is used to create the arguments that are passed to the vararg parameter. This case will not be flagged
 * by the rule since it doesn't suffer the performance penalty of an array copy.
 *
 * <noncompliant>
 * val strs = arrayOf("value one", "value two")
 * val foo = bar(*strs)
 *
 * fun bar(vararg strs: String) {
 *     strs.forEach { println(it) }
 * }
 * </noncompliant>
 *
 * <compliant>
 * // array copy skipped in this case since Kotlin 1.1.60
 * val foo = bar(*arrayOf("value one", "value two"))
 *
 * // array not passed so no array copy is required
 * val foo2 = bar("value one", "value two")
 *
 * fun bar(vararg strs: String) {
 *     strs.forEach { println(it) }
 * }
 * </compliant>
 */
@ActiveByDefault(since = "1.0.0")
class SpreadOperator(config: Config) :
    Rule(
        config,
        "In most cases using a spread operator causes a full copy of the array to be created before calling a " +
            "method. This may result in a performance penalty.",
    ) {

    private var annotationDepth: Int = 0

    override fun preVisit(root: FirFile) {
        annotationDepth = 0
    }

    override fun visitAnnotation(annotation: FirAnnotation) {
        annotationDepth++
        super.visitAnnotation(annotation)
        annotationDepth--
    }

    override fun visitAnnotationCall(annotationCall: FirAnnotationCall) {
        annotationDepth++
        super.visitAnnotationCall(annotationCall)
        annotationDepth--
    }

    override fun visitSpreadArgumentExpression(spreadArgumentExpression: FirSpreadArgumentExpression) {
        super.visitSpreadArgumentExpression(spreadArgumentExpression)
        if (annotationDepth > 0 ||
            spreadArgumentExpression.source?.kind != KtRealSourceElementKind ||
            spreadArgumentExpression.expression is FirCollectionLiteral ||
            spreadArgumentExpression.expression.canSkipArrayCopyForSpreadArgument()
        ) {
            return
        }
        report(
            Finding(
                Entity.from(spreadArgumentExpression, fileContext),
                "Used in this way a spread operator causes a full copy of the array to be created before " +
                    "calling a method. This may result in a performance penalty.",
            ),
        )
    }

    private fun FirExpression.canSkipArrayCopyForSpreadArgument(): Boolean =
        when (this) {
            is FirPropertyAccessExpression -> {
                val symbol = resolvedCallableSymbol() as? FirValueParameterSymbol
                // passing vararg parameters to vararg calls does not create a new copy
                symbol?.isVararg == true
            }

            is FirFunctionCall -> {
                val symbol = calleeSymbol()
                symbol is FirConstructorSymbol || symbol?.callableId?.asSingleFqName() in ARRAY_CALL_FQ_NAMES
            }

            else -> false
        }

    companion object {
        private val ARRAY_CALL_FQ_NAMES = setOf(
            FqName("kotlin.arrayOf"),
            FqName("kotlin.arrayOfNulls"),
            FqName("kotlin.emptyArray"),
            FqName("kotlin.booleanArrayOf"),
            FqName("kotlin.charArrayOf"),
            FqName("kotlin.intArrayOf"),
            FqName("kotlin.byteArrayOf"),
            FqName("kotlin.shortArrayOf"),
            FqName("kotlin.floatArrayOf"),
            FqName("kotlin.longArrayOf"),
            FqName("kotlin.doubleArrayOf"),
            FqName("kotlin.ubyteArrayOf"),
            FqName("kotlin.ushortArrayOf"),
            FqName("kotlin.uintArrayOf"),
            FqName("kotlin.ulongArrayOf"),
        )
    }
}
