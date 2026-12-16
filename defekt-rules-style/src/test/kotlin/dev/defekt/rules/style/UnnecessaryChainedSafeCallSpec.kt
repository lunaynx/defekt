package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.assertj.core.api.Assertions.assertThat as assertValuesThat
import org.junit.jupiter.api.Test

class UnnecessaryChainedSafeCallSpec {
    private val rule = UnnecessaryChainedSafeCall(Config.empty)

    @Test
    fun `reports non null assertion after one or more safe calls`() {
        val code = """
            class A(val b: B?)
            class B(val c: String?)

            fun test(a: A, nullableA: A?) {
                val shortChain = nullableA?.b!!
                val longChain = nullableA?.b?.c!!
            }
        """.trimIndent()

        val findings = rule.lint(code)

        assertThat(findings).hasSize(2)
        assertThat(findings).allMatch {
            it.message == "`!!` evaluates the result of the entire safe call chain. " +
                "Assert non-nullability on the specific nullable values before chaining further calls."
        }
    }

    @Test
    fun `reports Kotlin null check functions after a safe call chain`() {
        val code = """
            class A(val value: String?)

            fun test(a: A) {
                requireNotNull(a.value?.trim())
                checkNotNull(a.value?.trim())
            }
        """.trimIndent()

        val findings = rule.lint(code)

        assertValuesThat(findings.map { it.message }).containsExactly(
            "`requireNotNull` evaluates the result of the entire safe call chain. " +
                "Assert non-nullability on the specific nullable values before chaining further calls.",
            "`checkNotNull` evaluates the result of the entire safe call chain. " +
                "Assert non-nullability on the specific nullable values before chaining further calls."
        )
    }

    @Test
    fun `does not report null checks before later calls`() {
        val code = """
            class A(val b: B?)
            class B(val value: String)

            fun test(a: A) {
                val assertedValue = a.b!!.value
                val requiredValue = requireNotNull(a.b).value
                val checkedValue = checkNotNull(a.b).value
            }
        """.trimIndent()

        assertThat(rule.lint(code)).isEmpty()
    }

    @Test
    fun `does not report safe call chains without a null check`() {
        val code = """
            class A(val b: B?)
            class B(val c: String?)

            fun test(nullableA: A?) {
                val shortChain = nullableA?.b
                val longChain = nullableA?.b?.c
            }
        """.trimIndent()

        assertThat(rule.lint(code)).isEmpty()
    }
}
