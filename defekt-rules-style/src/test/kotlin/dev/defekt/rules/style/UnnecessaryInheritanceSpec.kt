package dev.defekt.rules.style

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class UnnecessaryInheritanceSpec {
    val subject = UnnecessaryInheritance(Config.empty)

    @Test
    fun `has unnecessary super type declarations`() {
        val findings = subject.lint(
            """
                class A : Any()
                class B : Object()
            """.trimIndent()
        )
        assertThat(findings).hasSize(2)
    }

    @Test
    fun `has no unnecessary super type declarations`() {
        val findings = subject.lint("class C : An()")
        assertThat(findings).isEmpty()
    }
}
