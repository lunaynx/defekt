package dev.defekt.rules.performance

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class UnnecessaryTemporaryInstantiationSpec {
    private val subject = UnnecessaryTemporaryInstantiation(Config.empty)

    @Test
    fun `temporary instantiation for conversion`() {
        val code = "val i = Integer(1).toString()"
        assertThat(subject.lint(code)).hasSize(1)
    }

    @Test
    fun `right conversion without instantiation`() {
        val code = "val i = Integer.toString(1)"
        assertThat(subject.lint(code)).isEmpty()
    }
}
