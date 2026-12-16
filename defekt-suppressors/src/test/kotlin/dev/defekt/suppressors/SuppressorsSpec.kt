package dev.defekt.suppressors

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class SuppressorsSpec {

    @Test
    fun `builds empty list when no suppressor options are configured`() {
        assertThat(buildSuppressors(buildRule())).isEmpty()
    }

    @Test
    fun `builds both annotation and function suppressors when both are configured`() {
        val rule = buildRule(
            "ignoreAnnotated" to listOf("Composable"),
            "ignoreFunction" to listOf("toString"),
        )
        assertThat(buildSuppressors(rule)).hasSize(2)
    }
}
