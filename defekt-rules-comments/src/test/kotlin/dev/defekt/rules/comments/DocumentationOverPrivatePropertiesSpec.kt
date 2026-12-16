package dev.defekt.rules.comments

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class DocumentationOverPrivatePropertiesSpec {
    private val subject = DocumentationOverPrivateProperty(Config.empty)

    @Test
    fun `reports private property with a comment`() {
        val code = """
            /**
             * asdf
             */
            private val v = 1
        """.trimIndent()
        val _ = assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report public property with a comment`() {
        val code = """
            /**
             * asdf
             */
            val v = 1
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }

    @Test
    fun `reports private property in class with a comment`() {
        val code = """
                class Test {
                /**
                 * asdf
                 */
                private val v = 1
            }
        """.trimIndent()
        val _ = assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `does not report public property in class with a comment`() {
        val code = """
            class Test {
                /**
                 * asdf
                 */
                val v = 1
            }
        """.trimIndent()
        assertThat(subject.lint(code)).isEmpty()
    }
}
