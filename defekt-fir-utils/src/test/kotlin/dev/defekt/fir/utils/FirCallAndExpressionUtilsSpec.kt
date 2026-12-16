package dev.defekt.fir.utils

import dev.defekt.fir.utils.testfixtures.FirTestHarness
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.expressions.FirBlock
import org.jetbrains.kotlin.fir.expressions.FirBooleanOperatorExpression
import org.jetbrains.kotlin.fir.expressions.FirCheckNotNullCall
import org.jetbrains.kotlin.fir.expressions.FirComparisonExpression
import org.jetbrains.kotlin.fir.expressions.FirDoWhileLoop
import org.jetbrains.kotlin.fir.expressions.FirElvisExpression
import org.jetbrains.kotlin.fir.expressions.FirEqualityOperatorCall
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirLiteralExpression
import org.jetbrains.kotlin.fir.expressions.FirReturnExpression
import org.jetbrains.kotlin.fir.expressions.FirSafeCallExpression
import org.jetbrains.kotlin.fir.expressions.FirStringConcatenationCall
import org.jetbrains.kotlin.fir.expressions.FirThrowExpression
import org.jetbrains.kotlin.fir.expressions.FirTryExpression
import org.jetbrains.kotlin.fir.expressions.FirWhenExpression
import org.jetbrains.kotlin.fir.expressions.FirWhileLoop
import org.jetbrains.kotlin.name.StandardClassIds
import org.junit.jupiter.api.Test

class FirCallAndExpressionUtilsSpec {

    @Test
    fun `resolves function call symbols, fqNames, arguments, and expression usage`() {
        val compiled = FirTestHarness.compile(
            """
                package sample

                fun helper(a: Int, b: String): String = "${'$'}a-${'$'}b"

                fun caller(x: String?): String {
                    println("side effect")
                    val res = helper(b = "two", a = 1)
                    val len = x?.length ?: 0
                    val forced = x!!
                    val eq = forced === "x"
                    val cmp = len < 10
                    val logic = eq && cmp || false
                    if (logic) {
                        for (i in 1..2) {
                            while (i < 0) {}
                        }
                        do {} while (false)
                    }
                    try {
                        when (len) {
                            0 -> throw IllegalArgumentException("zero")
                            else -> return res
                        }
                    } catch (e: Exception) {
                        return ""
                    }
                }
            """.trimIndent()
        )

        val calls = FirTestHarness.collectDescendants<FirFunctionCall>(compiled.file)
        val helperCall = calls.single { it.isCallTo("sample.helper") }
        assertThat(helperCall.calleeSymbol()?.fqName()).isEqualTo("sample.helper")
        assertThat(helperCall.argumentListExpressions()).hasSize(2)
        val mapping = helperCall.resolvedArgumentMapping()
        assertThat(mapping.values.map { it.name.asString() }).containsExactlyInAnyOrder("a", "b")

        val printlnCall = calls.single { it.isCallTo("kotlin.io.println") }
        val callerFn = FirTestHarness.collectDescendants<FirNamedFunction>(compiled.file)
            .single { it.name.asString() == "caller" }
        val callerBody = callerFn.body as FirBlock
        assertThat(printlnCall.isUsedAsExpression(callerBody)).isFalse()

        val stringTemplates = FirTestHarness.collectDescendants<FirStringConcatenationCall>(compiled.file)
        assertThat(stringTemplates).hasSize(1)
        assertThat(stringTemplates.single().isStringTemplate).isTrue()
        assertThat(stringTemplates.single().stringTemplateEntries).isNotEmpty()

        val literals = FirTestHarness.collectDescendants<FirLiteralExpression>(compiled.file)
        assertThat(literals.any { it.isNumericLiteral }).isTrue()
        assertThat(literals.any { it.isBooleanLiteral }).isTrue()
        assertThat(literals.any { it.isStringLiteral }).isTrue()

        assertThat(FirTestHarness.collectDescendants<FirSafeCallExpression>(compiled.file).single().isSafeCall).isTrue()
        assertThat(FirTestHarness.collectDescendants<FirCheckNotNullCall>(compiled.file).single().isNotNullAssertion).isTrue()
        assertThat(FirTestHarness.collectDescendants<FirElvisExpression>(compiled.file).single().isElvis).isTrue()

        val eqCalls = FirTestHarness.collectDescendants<FirEqualityOperatorCall>(compiled.file)
        assertThat(eqCalls.any { it.isEqualityOperator && it.isReferentialEquality }).isTrue()

        val cmpCalls = FirTestHarness.collectDescendants<FirComparisonExpression>(compiled.file)
        assertThat(cmpCalls.any { it.isComparisonOperator }).isTrue()

        val boolOps = FirTestHarness.collectDescendants<FirBooleanOperatorExpression>(compiled.file)
        assertThat(boolOps.any { it.isLogicalAnd }).isTrue()
        assertThat(boolOps.any { it.isLogicalOr }).isTrue()

        val whens = FirTestHarness.collectDescendants<FirWhenExpression>(compiled.file)
        assertThat(whens.count { it.isIfExpression }).isEqualTo(1)
        assertThat(whens.count { it.isWhenExpression }).isEqualTo(1)

        val whiles = FirTestHarness.collectDescendants<FirWhileLoop>(compiled.file)
        assertThat(whiles.any { it.isForLoop }).isTrue()
        assertThat(whiles.any { it.isWhileLoop }).isTrue()
        assertThat(FirTestHarness.collectDescendants<FirDoWhileLoop>(compiled.file).single().isDoWhileLoop).isTrue()

        assertThat(FirTestHarness.collectDescendants<FirTryExpression>(compiled.file).single().isTryExpression).isTrue()
        assertThat(FirTestHarness.collectDescendants<FirThrowExpression>(compiled.file).single().isThrowExpression).isTrue()
        assertThat(FirTestHarness.collectDescendants<FirReturnExpression>(compiled.file).any { it.isReturnExpression }).isTrue()

        // check ClassId + name helper
        val lengthCall = FirTestHarness.compile("fun f(s: String) = s.trim()")
        val trimCall = FirTestHarness.collectDescendants<FirFunctionCall>(lengthCall.file).single()
        assertThat(trimCall.isCallTo(StandardClassIds.String, "trim") || trimCall.isCallTo("kotlin.text.trim")).isTrue()
    }
}
