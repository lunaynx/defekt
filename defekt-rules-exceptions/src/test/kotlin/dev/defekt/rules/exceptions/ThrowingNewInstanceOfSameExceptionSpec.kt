package dev.defekt.rules.exceptions

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class ThrowingNewInstanceOfSameExceptionSpec {
    private val subject = ThrowingNewInstanceOfSameException(Config.empty)

    @Nested
    inner class `a catch block which rethrows a new instance of the caught exception` {
        private val code = """
            fun x() {
                try {
                } catch (e: IllegalStateException) {
                    throw IllegalStateException(e)
                }
            }
        """.trimIndent()

        @Test
        fun `should report`() {
            val findings = subject.lint(code)
            assertThat(findings).hasSize(1)
        }
    }

    @Nested
    inner class `a catch block which rethrows a new instance of another exception` {
        private val code = """
            fun x() {
                try {
                } catch (e: IllegalStateException) {
                    throw IllegalArgumentException(e)
                }
            }
        """.trimIndent()

        @Test
        fun `should not report`() {
            val findings = subject.lint(code)
            assertThat(findings).isEmpty()
        }
    }

    @Nested
    @DisplayName(
        "a catch block which throws a new instance of the same exception type without wrapping the caught exception",
    )
    inner class CatchBlockThrowingSameExceptionWithoutWrapping {
        private val code = """
            fun x() {
                try {
                } catch (e: IllegalStateException) {
                    throw IllegalStateException()
                }
            }
        """.trimIndent()

        @Test
        fun `should not report`() {
            val findings = subject.lint(code)
            assertThat(findings).isEmpty()
        }
    }
}
