package dev.defekt.rules.potentialbugs

import dev.defekt.api.Config
import dev.defekt.test.assertj.assertThat
import dev.defekt.test.lint
import org.junit.jupiter.api.Test

class ExplicitGarbageCollectionCallSpec {
    private val subject = ExplicitGarbageCollectionCall(Config.empty)

    @Test
    fun `reports garbage collector calls`() {
        val code = """
            fun f() {
                System.gc()
                Runtime.getRuntime().gc()
                System.runFinalization()
            }
        """.trimIndent()
        assertThat(subject.lint(code)).hasSize(3)
    }
}
